package id.serverpenyimpanan.android.ui.transfers

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.work.WorkInfo
import id.serverpenyimpanan.android.container
import id.serverpenyimpanan.android.ui.common.EmptyBox
import id.serverpenyimpanan.android.ui.common.formatBytes
import id.serverpenyimpanan.android.work.TransferItem
import id.serverpenyimpanan.android.work.Transfers

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TransfersScreen() {
    val transfers = LocalContext.current.container.transfers
    val items by transfers.items.collectAsState(initial = emptyList())
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Riwayat transfer") },
                actions = {
                    IconButton(onClick = { transfers.clearFinished() }) { Icon(Icons.Filled.CleaningServices, "Bersihkan riwayat yang selesai") }
                },
            )
        },
    ) { padding ->
        if (items.isEmpty()) {
            EmptyBox(Icons.Filled.CloudUpload, "Tidak ada upload atau unduhan", Modifier.padding(padding).fillMaxSize())
        } else {
            LazyColumn(Modifier.padding(padding).fillMaxSize()) {
                items(items, key = { it.id.toString() }) { item ->
                    TransferRow(
                        item,
                        onPause = { transfers.pause(item.id) },
                        onResume = { transfers.resume(item.id) },
                        onCancel = { transfers.cancel(item.id) },
                    )
                }
            }
        }
    }
}

@Composable
private fun TransferRow(item: TransferItem, onPause: () -> Unit, onResume: () -> Unit, onCancel: () -> Unit) {
    val running = item.state == WorkInfo.State.RUNNING && !item.paused
    val sizeText = if (item.total > 0) "${formatBytes(item.sent)} / ${formatBytes(item.total)}" else null
    val statusText = when {
        item.paused -> "Dijeda" + (sizeText?.let { " · $it" } ?: "")
        else -> when (item.state) {
            WorkInfo.State.RUNNING -> sizeText?.let { "${(item.progress * 100).toInt()}% · $it" } ?: "Berjalan…"
            WorkInfo.State.ENQUEUED, WorkInfo.State.BLOCKED -> "Menunggu (jaringan/antrean)"
            WorkInfo.State.SUCCEEDED -> if (item.total > 0) "Selesai · ${formatBytes(item.total)}" else "Selesai"
            WorkInfo.State.FAILED -> "Gagal: ${item.error ?: "tidak diketahui"}"
            WorkInfo.State.CANCELLED -> "Dibatalkan"
        }
    }
    ListItem(
        headlineContent = { Text(item.name.ifBlank { "(tanpa nama)" }, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        supportingContent = {
            Column {
                Text(
                    statusText,
                    color = if (item.state == WorkInfo.State.FAILED) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (running || (item.paused && item.total > 0)) {
                    if (item.total > 0) {
                        val animated by animateFloatAsState(item.progress, tween(400), label = "progress")
                        LinearProgressIndicator(progress = { animated }, modifier = Modifier.fillMaxWidth().padding(top = 4.dp))
                    } else {
                        LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 4.dp))
                    }
                }
            }
        },
        leadingContent = { TransferIndicator(item, running) },
        trailingContent = if (item.active || item.paused) {
            {
                Row {
                    when {
                        item.paused -> IconButton(onClick = onResume) { Icon(Icons.Filled.PlayArrow, "Lanjutkan") }
                        item.canPause -> IconButton(onClick = onPause) { Icon(Icons.Filled.Pause, "Jeda") }
                    }
                    IconButton(onClick = onCancel) { Icon(Icons.Filled.Cancel, "Batalkan") }
                }
            }
        } else {
            null
        },
    )
}

/**
 * Ikon status beranimasi:
 * - berjalan: cincin progres + panah yang bergerak naik (upload) atau turun (unduh),
 * - selesai: centang yang "muncul" dengan efek pegas,
 * - gagal/dijeda/menunggu: ikon diam.
 */
@Composable
private fun TransferIndicator(item: TransferItem, running: Boolean) {
    val baseIcon = when (item.kind) {
        Transfers.KIND_DOWNLOAD -> Icons.Filled.CloudDownload
        Transfers.KIND_BACKUP -> Icons.Filled.PhotoLibrary
        else -> Icons.Filled.CloudUpload
    }
    Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
        when {
            item.paused -> Icon(Icons.Filled.Pause, null, tint = MaterialTheme.colorScheme.tertiary)
            item.state == WorkInfo.State.SUCCEEDED -> {
                val scale = remember { Animatable(0.3f) }
                LaunchedEffect(Unit) {
                    scale.animateTo(1f, spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessLow))
                }
                Icon(
                    Icons.Filled.CheckCircle, null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(32.dp).graphicsLayer { scaleX = scale.value; scaleY = scale.value },
                )
            }
            item.state == WorkInfo.State.FAILED -> Icon(Icons.Filled.Error, null, tint = MaterialTheme.colorScheme.error)
            running -> {
                if (item.total > 0) {
                    val animated by animateFloatAsState(item.progress, tween(400), label = "ring")
                    CircularProgressIndicator(
                        progress = { animated },
                        modifier = Modifier.fillMaxSize(),
                        strokeWidth = 3.dp,
                        trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                    )
                } else {
                    CircularProgressIndicator(Modifier.fillMaxSize(), strokeWidth = 3.dp)
                }
                val transition = rememberInfiniteTransition(label = "arrow")
                val shift by transition.animateFloat(
                    initialValue = 0f,
                    targetValue = 1f,
                    animationSpec = infiniteRepeatable(tween(900, easing = FastOutSlowInEasing), RepeatMode.Restart),
                    label = "shift",
                )
                val up = item.kind != Transfers.KIND_DOWNLOAD
                val arrow = if (up) Icons.Filled.ArrowUpward else Icons.Filled.ArrowDownward
                Icon(
                    arrow, null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp).graphicsLayer {
                        val dy = (shift - 0.5f) * 10.dp.toPx()
                        translationY = if (up) -dy else dy
                        alpha = 1f - kotlin.math.abs(shift - 0.5f)
                    },
                )
            }
            else -> Icon(baseIcon, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
