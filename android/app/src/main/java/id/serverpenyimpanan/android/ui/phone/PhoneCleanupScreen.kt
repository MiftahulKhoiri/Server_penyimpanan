package id.serverpenyimpanan.android.ui.phone

import android.media.MediaScannerConnection
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import id.serverpenyimpanan.android.AppContainer
import id.serverpenyimpanan.android.data.api.ApiException
import id.serverpenyimpanan.android.data.api.FileCheckItem
import id.serverpenyimpanan.android.data.local.checkOnServer
import id.serverpenyimpanan.android.data.local.sha256Of
import id.serverpenyimpanan.android.ui.account.SubScaffold
import id.serverpenyimpanan.android.ui.common.appViewModel
import id.serverpenyimpanan.android.ui.common.formatBytes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Kosongkan penyimpanan HP: hapus dari HP HANYA file yang isinya terbukti sama (SHA-256 + ukuran)
 * dengan file Anda di server. File yang belum di-backup tidak pernah disentuh.
 */
class PhoneCleanupViewModel(private val app: AppContainer) : ViewModel() {
    sealed interface State {
        data object Idle : State
        data class Scanning(val text: String, val progress: Float?) : State
        data class Ready(val files: List<File>, val bytes: Long, val scanned: Int) : State
        data class Deleting(val done: Int, val total: Int) : State
        data class Finished(val deleted: Int, val bytes: Long, val failed: Int) : State
        data class Failed(val message: String) : State
    }

    var state by mutableStateOf<State>(State.Idle)
        private set
    private var job: Job? = null

    fun scan() {
        job?.cancel()
        job = viewModelScope.launch {
            try {
                state = State.Scanning("Mencari file di HP…", null)
                val all = withContext(Dispatchers.IO) {
                    val roots = PhoneStorage.volumes(app.context).map { it.root }
                    roots.flatMap { r -> PhoneStorage.cleanupFolders.map { File(r, it) } }.flatMap { folder ->
                        folder.walkTopDown()
                            .onEnter { !it.name.startsWith(".") }
                            .filter { it.isFile && !it.name.startsWith(".") && it.length() > 0 }
                            .toList()
                    }
                }
                state = State.Scanning("Mencocokkan ${all.size} file dengan server…", null)
                val api = app.client().api
                val byName = checkOnServer(api, all.map { FileCheckItem(it.name, it.length()) })
                val candidates = all.filterIndexed { i, _ -> byName.getOrNull(i)?.exists == true }
                // Verifikasi isi: hitung SHA-256 tiap kandidat, hanya yang cocok persis yang boleh dihapus.
                val hashed = ArrayList<FileCheckItem>(candidates.size)
                candidates.forEachIndexed { i, f ->
                    state = State.Scanning("Memeriksa isi file ${i + 1} dari ${candidates.size}…", (i + 1f) / candidates.size)
                    hashed += FileCheckItem(f.name, f.length(), sha256Of(f))
                }
                val verified = checkOnServer(api, hashed)
                val safe = candidates.filterIndexed { i, _ -> hashed[i].sha256 != null && verified.getOrNull(i)?.verified == true }
                state = State.Ready(safe, safe.sumOf { it.length() }, all.size)
            } catch (e: ApiException) {
                state = State.Failed(e.message ?: "Tidak bisa menghubungi server")
            }
        }
    }

    fun delete(context: android.content.Context) {
        val ready = state as? State.Ready ?: return
        job = viewModelScope.launch {
            var deleted = 0
            var bytes = 0L
            var failed = 0
            val paths = ArrayList<String>()
            ready.files.forEachIndexed { i, f ->
                state = State.Deleting(i + 1, ready.files.size)
                val size = f.length()
                val ok = withContext(Dispatchers.IO) { f.delete() }
                if (ok) { deleted++; bytes += size; paths += f.path } else failed++
            }
            if (paths.isNotEmpty()) MediaScannerConnection.scanFile(context.applicationContext, paths.toTypedArray(), null, null)
            state = State.Finished(deleted, bytes, failed)
        }
    }
}

@Composable
fun PhoneCleanupScreen(onBack: () -> Unit) {
    val vm = appViewModel(key = "phone-cleanup") { PhoneCleanupViewModel(it) }
    val context = LocalContext.current
    var confirm by remember { mutableStateOf(false) }
    val access = PhoneStorage.hasAccess(context)

    SubScaffold("Kosongkan penyimpanan HP", onBack) { modifier ->
        Column(
            modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(Icons.Filled.CleaningServices, null, tint = PhoneColor, modifier = Modifier.size(56.dp))
            Spacer(Modifier.height(12.dp))
            Text(
                "Menghapus dari HP hanya file yang SUDAH tersimpan di server dengan isi yang sama persis " +
                    "(dicek sidik SHA-256). File yang belum di-backup tidak disentuh. Folder yang diperiksa: " +
                    "DCIM, Pictures, Movies, Download, Documents, Music.",
                style = MaterialTheme.typography.bodyMedium,
            )
            Spacer(Modifier.height(20.dp))
            if (!access) {
                Text("Izinkan \"Akses semua file\" dulu lewat menu File di HP.", color = MaterialTheme.colorScheme.error)
                return@Column
            }
            when (val s = vm.state) {
                PhoneCleanupViewModel.State.Idle -> Button(onClick = vm::scan) { Text("Periksa HP") }
                is PhoneCleanupViewModel.State.Scanning -> {
                    Text(s.text)
                    Spacer(Modifier.height(8.dp))
                    val p = s.progress
                    if (p != null) {
                        LinearProgressIndicator(progress = { p }, modifier = Modifier.fillMaxWidth())
                    } else {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                    }
                }
                is PhoneCleanupViewModel.State.Ready -> {
                    Text("${s.files.size} file aman dihapus", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                    Text("Membebaskan ${formatBytes(s.bytes)} · dari ${s.scanned} file yang diperiksa")
                    Spacer(Modifier.height(16.dp))
                    if (s.files.isNotEmpty()) {
                        Button(
                            onClick = { confirm = true },
                            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                        ) { Text("Hapus ${s.files.size} file dari HP") }
                        Spacer(Modifier.height(12.dp))
                        Text("Contoh:", style = MaterialTheme.typography.labelMedium)
                        s.files.take(8).forEach { Text("• ${PhoneStorage.relative(it)}", style = MaterialTheme.typography.bodySmall) }
                        if (s.files.size > 8) Text("… dan ${s.files.size - 8} lainnya", style = MaterialTheme.typography.bodySmall)
                    } else {
                        Text("Tidak ada yang perlu dihapus. Unggah dulu file ke server agar bisa dikosongkan.")
                    }
                    TextButton(onClick = vm::scan) { Text("Periksa ulang") }
                }
                is PhoneCleanupViewModel.State.Deleting -> {
                    Text("Menghapus ${s.done} dari ${s.total}…")
                    LinearProgressIndicator(progress = { s.done.toFloat() / s.total }, modifier = Modifier.fillMaxWidth())
                }
                is PhoneCleanupViewModel.State.Finished -> {
                    Icon(Icons.Filled.PhoneAndroid, null, tint = PhoneColor)
                    Text("${s.deleted} file dihapus, ${formatBytes(s.bytes)} ruang HP kembali", style = MaterialTheme.typography.titleMedium)
                    if (s.failed > 0) Text("${s.failed} file gagal dihapus", color = MaterialTheme.colorScheme.error)
                    TextButton(onClick = vm::scan) { Text("Periksa lagi") }
                }
                is PhoneCleanupViewModel.State.Failed -> {
                    Text(s.message, color = MaterialTheme.colorScheme.error)
                    Button(onClick = vm::scan) { Text("Coba lagi") }
                }
            }
        }
    }

    val ready = vm.state as? PhoneCleanupViewModel.State.Ready
    if (confirm && ready != null) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text("Hapus ${ready.files.size} file dari HP?") },
            text = { Text("Semua file ini sudah ada di server dengan isi yang sama. ${formatBytes(ready.bytes)} akan dibebaskan. Tidak bisa dibatalkan di HP.") },
            confirmButton = {
                TextButton(onClick = { confirm = false; vm.delete(context) }) {
                    Text("Hapus", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text("Batal") } },
        )
    }
}
