package dev.rylry.clip

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.net.toUri
import java.io.IOException

lateinit var mediaPlayer: MediaPlayer

@Composable
fun PlaybackTab(viewModel: MainViewModel) {
    val context = LocalContext.current
    val files = remember(context) { context.filesDir.listFiles()?.filterNotNull() ?: emptyList() }
    LazyColumn(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.fillMaxSize()
    ) {
        items(files) { file ->
            Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxSize().padding(16.dp)
            ) {
                Text(
                        text = file.name,
                        fontSize = 15.sp,
                        color = MaterialTheme.colorScheme.primary,
                )
                TextButton(onClick = { playFromUri(context, file.toUri()) }) {
                    Text(text = "Play", fontSize = 15.sp, color = MaterialTheme.colorScheme.primary)
                }
            }
        }
    }
}

fun playFromUri(context: Context, mediaUri: Uri) {

    val attributes =
            AudioAttributes.Builder()
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .build()

    try {
        if (::mediaPlayer.isInitialized) {
            mediaPlayer.release()
        }
        mediaPlayer =
                MediaPlayer().apply {
                    setAudioAttributes(attributes)
                    setDataSource(context.applicationContext, mediaUri)
                    setOnPreparedListener { it.start() }
                    setOnCompletionListener { it.release() }
                    prepareAsync()
                }
    } catch (e: IOException) {
        e.printStackTrace()
    }
}
