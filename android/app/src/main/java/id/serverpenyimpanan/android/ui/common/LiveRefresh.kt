package id.serverpenyimpanan.android.ui.common

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay

/**
 * Pemantauan real-time: jalankan [block] tiap [periodMs] selama layar ini tampil dan aplikasi di depan.
 * Berhenti sendiri saat layar ditutup atau aplikasi ke latar belakang, jadi server tidak terbebani.
 */
@Composable
fun LiveRefresh(enabled: Boolean = true, periodMs: Long = 3_000, block: suspend () -> Unit) {
    if (!enabled) return
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val current by rememberUpdatedState(block)
    LaunchedEffect(lifecycle, periodMs) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                delay(periodMs)
                current()
            }
        }
    }
}
