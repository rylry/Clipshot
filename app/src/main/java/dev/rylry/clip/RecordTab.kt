package dev.rylry.clip

import android.content.ComponentName
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import android.widget.NumberPicker
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlin.math.max
import kotlin.math.min
import kotlin.random.Random
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

/**
 * RecordTab - Compose UI:
 *
 * Top: animated waveform (fast) Middle: clock-style scrollable inputs (hours / minutes / seconds)
 * Timer: countdown display (mm:ss:cs) counting hundredths (10ms ticks) Bottom: Clip button +
 * Start/Stop
 *
 * Accepts MainViewModel for actions (start/stop/clip). Replace calls as needed.
 */
@Composable
fun RecordTab(viewModel: MainViewModel) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var recordingService by remember { mutableStateOf<RecordingService?>(null) }
    val connection = remember {
        object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
                val binder = service as RecordingService.AudioServiceBinder
                recordingService = binder.getService()
            }

            override fun onServiceDisconnected(name: ComponentName?) {
                recordingService = null
            }
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> {
                    val intent = Intent(context, RecordingService::class.java)
                    context.bindService(intent, connection, 0)
                }
                Lifecycle.Event.ON_STOP -> {
                    // Check nullity instead of a boolean
                    if (recordingService != null) {
                        // context.unbindService(connection)
                        // recordingService = null // Clear it immediately
                    }
                }
                else -> {}
            }
        }

        lifecycleOwner.lifecycle.addObserver(observer)

        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            if (recordingService != null) {
                // context.unbindService(connection)
                recordingService = null
            }
        }
    }

    // NumberPicker-backed state
    var hours by remember { mutableStateOf(0) } // 0 .. 999
    var minutes by remember { mutableStateOf(0) } // 0 .. 59
    var seconds by remember { mutableStateOf(0) } // 0 .. 59

    // Timer state (centiseconds = 1/100 second)
    var endNanos by remember { mutableStateOf(0L) } // centiseconds remaining
    var running by remember { mutableStateOf(false) } // is countdown running

    // Waveform state: a list of amplitude floats, newer values added at right
    val waveformSize = 64
    val amplitudes = remember {
        mutableStateListOf<Float>().apply {
            repeat(waveformSize) { add(0.02f + Random.nextFloat() * 0.02f) }
        }
    }

    // When user toggles start: compute the total centiseconds from pickers
    fun endNanos(): Long {
        // clamp large values safely
        val h = max(0, min(999, hours))
        val m = max(0, min(59, minutes))
        val s = max(0, min(59, seconds))
        return (h.toLong() * 3600 + m.toLong() * 60 + s.toLong()) * 1_000_000_000 +
                System.nanoTime()
    }

    // Start/stop actions
    fun start() {
        running = true
        context.sendBroadcast(Intent("dev.rylry.SAVE_BUFFERS"))
        val intent =
                Intent(context, RecordingService::class.java).apply {
                    putExtra("END_NANOS", endNanos())
                }

        // 1. Start the foreground service
        ContextCompat.startForegroundService(context, intent)

        // 2. Immediately bind to it so the UI connects right away
        context.bindService(intent, connection, 0)
    }

    fun stop() {
        running = false
        context.sendBroadcast(Intent("dev.rylry.STOP_RECORDING"))
    }

    // Waveform animation coroutine: faster updates (~30-60 FPS)
    LaunchedEffect(Unit) {
        while (isActive) {
            val amp = NativeAudio.queryWaveform() / 16384.0f
            // push and pop to simulate scrolling waveform
            if (amplitudes.size >= waveformSize) amplitudes.removeAt(0)
            amplitudes.add(amp.coerceIn(0.01f, 1.0f))
            // roughly 30-60 FPS; choose 20ms for 50 FPS -> smooth
            delay(30L)
        }
    }

    // UI layout
    Column(
            modifier = Modifier.fillMaxSize().padding(16.dp),
            verticalArrangement = Arrangement.SpaceEvenly,
            horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
                text = if (running) "Recording" else "Idle",
                fontSize = 30.sp,
                color = if (running) Color.Red else MaterialTheme.colorScheme.primary,
        )
        // Waveform canvas at top
        WaveformCanvas(
                amplitudes = amplitudes,
                modifier =
                        Modifier.fillMaxWidth()
                                .height(150.dp)
                                .padding(horizontal = 16.dp)
                                .background(MaterialTheme.colorScheme.background)
        )

        // Clock-style scrollable inputs (NumberPickers)
        Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 0.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
        ) {
            NumberPickerColumn(label = "Hours", value = hours, rangeStart = 0, rangeEnd = 999) { new
                ->
                hours = new
            }

            Spacer(modifier = Modifier.width(8.dp))

            NumberPickerColumn(label = "Min", value = minutes, rangeStart = 0, rangeEnd = 59) { new
                ->
                minutes = new
            }

            Spacer(modifier = Modifier.width(8.dp))

            NumberPickerColumn(label = "Sec", value = seconds, rangeStart = 0, rangeEnd = 59) { new
                ->
                seconds = new
            }
        }

        var remaining by remember { mutableStateOf(0L) }

        LaunchedEffect(Unit) {
            while (isActive) {

                val serviceEndNanos = recordingService?.getEndNanos() ?: endNanos

                remaining = ((serviceEndNanos - System.nanoTime()) / 10_000_000L).coerceAtLeast(0)

                if (running && remaining <= 0) {
                    running = false
                }

                if (!running && remaining > 0) {
                    running = true
                }

                delay(16)
            }
        }
        // Visible countdown timer (mm:ss:cs)
        val totalSeconds = remaining / 100L
        val totalMinutes = (totalSeconds / 60L).toLong()
        val displayHours = (totalMinutes / 60L).toLong()
        val displayMinutes = (totalMinutes % 60L).toLong()
        val displaySeconds = (totalSeconds % 60L).toLong()
        val centis = (remaining % 100L).toInt()

        Text(
                text =
                        String.format(
                                "%d:%02d:%02d.%02d",
                                displayHours,
                                displayMinutes,
                                displaySeconds,
                                centis
                        ),
                fontSize = 36.sp,
                color = if (running) Color.Red else MaterialTheme.colorScheme.primary
        )

        // Buttons row: Clip, Start/Stop
        Row(
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
        ) {
            // Clip button: capture current buffer without stopping
            Button(onClick = { context.sendBroadcast(Intent("dev.rylry.SAVE_BUFFERS")) }) {
                Text("Clip")
            }

            // Start/Stop button
            Button(
                    onClick = {
                        if (running) {
                            stop()
                        } else {
                            start()
                        }
                    }
            ) { Text(if (running) "Stop" else "Start") }
        }
    }
}

/** Canvas-based waveform drawing */
@Composable
private fun WaveformCanvas(amplitudes: List<Float>, modifier: Modifier = Modifier) {
    val density = LocalDensity.current
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val cols = amplitudes.size.coerceAtLeast(1)
        val colWidth = w / cols
        val gap = colWidth * 0.15f
        val barWidth = (colWidth - gap).coerceAtLeast(1f)
        for (i in amplitudes.indices) {
            val amp = amplitudes[i].coerceIn(0f, 1f)
            val barH = amp * h
            val left = i * colWidth + gap * 0.5f
            val top = (h - barH) / 2f
            val right = left + barWidth
            val bottom = top + barH
            drawRect(
                    Color.Blue,
                    topLeft = androidx.compose.ui.geometry.Offset(left, top),
                    size = androidx.compose.ui.geometry.Size(barWidth, barH),
                    style = Fill
            )
        }
    }
}

/** NumberPicker wrapped for Compose via AndroidView */
@Composable
private fun NumberPickerColumn(
        label: String,
        value: Int,
        rangeStart: Int,
        rangeEnd: Int,
        onValueChange: (Int) -> Unit
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(text = label, fontSize = 12.sp, color = Color.Gray)
        AndroidView(
                factory = { ctx ->
                    NumberPicker(ctx).apply {
                        minValue = rangeStart
                        maxValue = rangeEnd
                        wrapSelectorWheel = true
                        setOnValueChangedListener { _, _, newVal -> onValueChange(newVal) }
                        // visual tuning (optional)
                        descendantFocusability = NumberPicker.FOCUS_BLOCK_DESCENDANTS
                    }
                },
                update = { np -> if (np.value != value) np.value = value },
                modifier = Modifier.width(88.dp).height(120.dp)
        )
    }
}
