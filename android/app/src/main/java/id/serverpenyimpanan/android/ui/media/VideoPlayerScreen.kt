package id.serverpenyimpanan.android.ui.media

import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import android.content.ComponentName
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.VideoSize
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.PlayerView
import id.serverpenyimpanan.android.container

/**
 * Pemutar video/audio streaming lewat [id.serverpenyimpanan.android.media.PlaybackService]:
 * musik tetap berputar di latar belakang (kontrol di notifikasi); video dijeda saat aplikasi
 * ditinggal dan berhenti saat layar ini ditutup. Server mendukung Range sehingga bisa di-seek.
 */
@OptIn(UnstableApi::class)
@Composable
fun VideoPlayerScreen(fileId: String, title: String, onBack: () -> Unit, url: String? = null) {
    val context = LocalContext.current
    val container = context.container
    var controller by remember { mutableStateOf<MediaController?>(null) }
    DisposableEffect(fileId, url) {
        val token = SessionToken(context, ComponentName(context, id.serverpenyimpanan.android.media.PlaybackService::class.java))
        val future = MediaController.Builder(context, token).buildAsync()
        future.addListener({
            val c = runCatching { future.get() }.getOrNull() ?: return@addListener
            val item = MediaItem.Builder()
                .setUri(url ?: container.client().streamUrl(fileId))
                .setMediaId(url ?: fileId)
                .setMediaMetadata(MediaMetadata.Builder().setTitle(title).setDisplayTitle(title).build())
                .build()
            c.setMediaItem(item)
            c.prepare()
            c.playWhenReady = true
            controller = c
        }, ContextCompat.getMainExecutor(context))
        onDispose {
            controller?.let { c ->
                // Video berhenti saat layar ditutup; audio (tanpa gambar) terus berputar di latar.
                if (c.videoSize != VideoSize.UNKNOWN) c.stop()
            }
            controller = null
            MediaController.releaseFuture(future)
        }
    }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(controller, lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            val c = controller
            if (event == Lifecycle.Event.ON_PAUSE && c != null && c.videoSize != VideoSize.UNKNOWN) c.pause()
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(
            factory = {
                PlayerView(it).apply {
                    setShowBuffering(PlayerView.SHOW_BUFFERING_ALWAYS)
                }
            },
            update = { it.player = controller },
            modifier = Modifier.fillMaxSize(),
        )
        Row(
            Modifier.fillMaxWidth().background(Color.Black.copy(alpha = 0.4f)).statusBarsPadding(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Kembali", tint = Color.White) }
            Text(title, color = Color.White, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
