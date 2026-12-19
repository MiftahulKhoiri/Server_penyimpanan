package id.serverpenyimpanan.android.ui.external

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.HealthAndSafety
import androidx.compose.material.icons.filled.Help
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoveDown
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import id.serverpenyimpanan.android.container
import id.serverpenyimpanan.android.data.api.ApiException
import id.serverpenyimpanan.android.data.api.AutoMigrateRequest
import id.serverpenyimpanan.android.data.api.DiskHealthOut
import id.serverpenyimpanan.android.data.api.MigrateRequest
import id.serverpenyimpanan.android.data.api.MountRequest
import id.serverpenyimpanan.android.data.api.PartitionOut
import id.serverpenyimpanan.android.data.api.ReadOnlyRequest
import id.serverpenyimpanan.android.data.api.ServerApi
import id.serverpenyimpanan.android.data.api.apiCall
import id.serverpenyimpanan.android.ui.common.toast
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Lokasi mount Disk USB di server (sama dengan EXTERNAL_DISKS_ROOT). */
private const val EXTERNAL_ROOT = "/media/penyimpanan"

/**
 * Pantau job "migrate" sampai selesai; [onProgress] menerima langkah terakhir.
 * Server mati selama penyalinan, jadi request yang gagal diabaikan.
 */
suspend fun watchMigration(api: ServerApi, previousId: Int, onProgress: (String) -> Unit): String {
    delay(2_000)
    var offline = 0
    while (true) {
        val job = runCatching { apiCall { api.storageSetupJob() }.job }.getOrNull()
        if (job == null) {
            offline++
            onProgress("Server berhenti sementara selama data disalin. Jangan cabut disk…")
            if (offline > 3600) return "Server belum kembali. Coba muat ulang nanti."
        } else if (job.id > previousId && job.op == "migrate") {
            offline = 0
            if (!job.isRunning) {
                return if (job.status == "succeeded") job.message ?: "Selesai" else "Gagal: ${job.message ?: job.errorCode}"
            }
            onProgress(job.steps.lastOrNull() ?: "Memindahkan penyimpanan…")
        }
        delay(2_000)
    }
}

private fun healthLabel(status: String): Pair<String, Color> = when (status) {
    "good" -> "Sehat" to Color(0xFF2E7D32)
    "warning" -> "Perlu perhatian" to Color(0xFFEF6C00)
    "bad" -> "Buruk, segera salin data" to Color(0xFFC62828)
    else -> "Tidak didukung" to Color(0xFF757575)
}

@Composable
private fun HealthIcon(status: String) {
    val (_, color) = healthLabel(status)
    val icon = when (status) {
        "good" -> Icons.Filled.CheckCircle
        "warning" -> Icons.Filled.Warning
        "bad" -> Icons.Filled.Error
        else -> Icons.Filled.Help
    }
    Icon(icon, null, tint = color, modifier = Modifier.size(28.dp))
}

/** Isi ringkas kesehatan disk (S.M.A.R.T.) + tombol tes singkat. Dipakai di Disk USB dan Admin > Disk. */
@Composable
fun DiskHealthSection(disk: String) {
    val context = LocalContext.current
    val api = context.container.client().api
    val scope = rememberCoroutineScope()
    var health by remember { mutableStateOf<DiskHealthOut?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(true) }
    var reload by remember { mutableStateOf(0) }
    LaunchedEffect(disk, reload) {
        loading = true
        try {
            health = apiCall { api.diskHealth(disk) }
            error = null
        } catch (e: ApiException) {
            error = e.message
        }
        loading = false
    }
    // Selama tes berjalan, perbarui tiap 15 detik.
    LaunchedEffect(health?.testRunning) {
        if (health?.testRunning == true) {
            delay(15_000)
            reload++
        }
    }
    Column(Modifier.fillMaxWidth()) {
        Text("Kesehatan disk", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
        if (loading && health == null) LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 8.dp))
        error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        health?.let { h ->
            val (label, color) = healthLabel(h.status)
            Row(Modifier.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                HealthIcon(h.status)
                Column(Modifier.padding(start = 10.dp)) {
                    Text(label, color = color, style = MaterialTheme.typography.titleMedium)
                    h.model?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                }
            }
            val facts = listOfNotNull(
                h.temperatureC?.let { "Suhu $it °C" },
                h.powerOnHours?.let { "Dipakai $it jam (±${it / 24} hari)" },
                h.reallocatedSectors?.let { "Sektor dipindah: $it" },
                h.pendingSectors?.let { "Sektor menunggu: $it" },
                h.uncorrectableSectors?.let { "Sektor rusak: $it" },
                h.percentageUsed?.let { "Umur pakai: $it%" },
            )
            facts.forEach { Text(it, style = MaterialTheme.typography.bodyMedium) }
            h.problems.forEach { Text("• $it", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            when {
                h.testRunning -> Text(
                    "Tes singkat berjalan… sisa ${h.testRemainingPercent ?: 0}%",
                    style = MaterialTheme.typography.bodySmall,
                )
                h.lastTest != null -> Text(
                    "Tes terakhir: ${h.lastTest.type} · ${h.lastTest.result}",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (h.lastTest.passed) MaterialTheme.colorScheme.outline else MaterialTheme.colorScheme.error,
                )
            }
            Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (h.status != "unsupported") {
                    OutlinedButton(enabled = !h.testRunning, onClick = {
                        scope.launch {
                            try {
                                context.toast(apiCall { api.diskSelfTest(disk) }.detail)
                                reload++
                            } catch (e: ApiException) {
                                context.toast(e.message ?: "Gagal memulai tes")
                            }
                        }
                    }) { Text("Tes singkat") }
                }
                TextButton(enabled = !loading, onClick = { reload++ }) { Text("Muat ulang") }
            }
        }
    }
}

@Composable
fun DiskHealthDialog(disk: String, title: String, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Filled.HealthAndSafety, null) },
        title = { Text(title) },
        text = { Column(Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState())) { DiskHealthSection(disk) } },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Tutup") } },
    )
}

/**
 * Satu-satunya tempat mengatur disk yang dicolok: kesehatan, kunci hanya-baca, jadikan tujuan backup,
 * dan pindahkan penyimpanan utama ke disk ini.
 */
@Composable
fun DiskSettingsDialog(diskId: String, label: String, onDismiss: () -> Unit, onChanged: () -> Unit) {
    val context = LocalContext.current
    val api = context.container.client().api
    val scope = rememberCoroutineScope()
    var part by remember { mutableStateOf<PartitionOut?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf<String?>(null) }
    var confirmBackup by remember { mutableStateOf(false) }
    var confirmMigrate by remember { mutableStateOf(false) }
    var reload by remember { mutableStateOf(0) }
    LaunchedEffect(diskId, reload) {
        try {
            val setup = apiCall { api.storageSetup() }
            part = setup.partitions.firstOrNull { it.mountpoint == "$EXTERNAL_ROOT/$diskId" }
            error = if (part == null) "Disk tidak ditemukan di daftar server" else null
        } catch (e: ApiException) {
            error = e.message
        }
    }

    AlertDialog(
        onDismissRequest = { if (busy == null) onDismiss() },
        title = { Text("Atur disk: $label") },
        text = {
            Column(Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState())) {
                busy?.let {
                    Text(it, style = MaterialTheme.typography.bodyMedium)
                    LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 8.dp))
                }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                val p = part
                if (p != null) {
                    Text(
                        listOfNotNull(p.path, p.fstype, p.model, p.uuid?.take(8)).joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.outline,
                    )
                    DiskHealthSection(p.disk)
                    HorizontalDivider(Modifier.padding(vertical = 8.dp))
                    val locked = p.readOnlyLocked
                    ListItem(
                        headlineContent = { Text("Kunci hanya-baca") },
                        supportingContent = {
                            Text("Isi disk tidak bisa diubah dari server. Berlaku setelah disk dicolok ulang.")
                        },
                        leadingContent = { Icon(Icons.Filled.Lock, null) },
                        trailingContent = { Switch(checked = locked, onCheckedChange = null) },
                        modifier = Modifier.clickable(enabled = busy == null && p.uuid != null) {
                            scope.launch {
                                try {
                                    apiCall { api.setDiskReadOnly(ReadOnlyRequest(p.uuid!!, !locked)) }
                                    context.toast(if (!locked) "Disk dikunci hanya-baca" else "Kunci hanya-baca dibuka")
                                    reload++
                                } catch (e: ApiException) {
                                    context.toast(e.message ?: "Gagal")
                                }
                            }
                        },
                    )
                    val usable = p.canMigrate && !locked
                    val why = when {
                        locked -> "Buka kunci hanya-baca dulu."
                        !p.canMigrate -> "Butuh disk berformat ext4/xfs/btrfs/f2fs."
                        else -> null
                    }
                    if (p.role == "hdd") ListItem(
                        headlineContent = { Text("Berhenti jadikan tujuan backup") },
                        supportingContent = { Text("Backup otomatis aktif di disk ini. File di backup/ tidak dihapus.") },
                        leadingContent = { Icon(Icons.Filled.Backup, null, tint = MaterialTheme.colorScheme.primary) },
                        modifier = Modifier.clickable(enabled = busy == null) {
                            scope.launch {
                                busy = "Menghentikan backup ke disk ini…"
                                try {
                                    context.toast(apiCall { api.unmountDisk("hdd") }.detail)
                                    delay(8_000)
                                    reload++
                                } catch (e: ApiException) {
                                    error = e.message
                                } finally {
                                    busy = null
                                }
                            }
                        },
                    ) else ListItem(
                        headlineContent = { Text("Jadikan tujuan backup") },
                        supportingContent = { Text(why ?: "Backup otomatis tiap 24 jam ke folder backup/ di disk ini. Disk tetap bisa dibuka.") },
                        leadingContent = { Icon(Icons.Filled.Backup, null) },
                        modifier = Modifier.clickable(enabled = usable && busy == null) { confirmBackup = true },
                    )
                    ListItem(
                        headlineContent = { Text("Pindahkan penyimpanan ke sini") },
                        supportingContent = { Text(why ?: "Semua file dan database server dipindah dari eMMC ke disk ini.") },
                        leadingContent = { Icon(Icons.Filled.MoveDown, null) },
                        modifier = Modifier.clickable(enabled = usable && busy == null) { confirmMigrate = true },
                    )
                }
            }
        },
        confirmButton = { TextButton(enabled = busy == null, onClick = onDismiss) { Text("Tutup") } },
    )

    val p = part
    if (confirmBackup && p?.uuid != null) {
        AlertDialog(
            onDismissRequest = { confirmBackup = false },
            title = { Text("Jadikan tujuan backup?") },
            text = {
                Text(
                    "Backup server disimpan di folder backup/ pada $label, otomatis setiap 24 jam. " +
                        "Disk tetap bisa dibuka di Disk USB, tidak diformat, dan file lain tidak disentuh. " +
                        "Server dijalankan ulang sebentar.",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmBackup = false
                    scope.launch {
                        busy = "Memasang sebagai HDD backup…"
                        try {
                            val out = apiCall { api.mountDisk("hdd", MountRequest(p.uuid)) }
                            context.toast(out.detail)
                            if (out.restarting) {
                                busy = "Server dijalankan ulang…"
                                delay(8_000)
                                reload++
                            } else {
                                onChanged()
                                onDismiss()
                            }
                        } catch (e: ApiException) {
                            error = e.message
                        } finally {
                            busy = null
                        }
                    }
                }) { Text("Jadikan backup") }
            },
            dismissButton = { TextButton(onClick = { confirmBackup = false }) { Text("Batal") } },
        )
    }
    if (confirmMigrate && p?.uuid != null) {
        var auto by remember { mutableStateOf(false) }
        var wipe by remember { mutableStateOf(true) }
        AlertDialog(
            onDismissRequest = { confirmMigrate = false },
            title = { Text("Pindahkan penyimpanan ke $label?") },
            text = {
                Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState())) {
                    Text(
                        "Data disalin lalu diperiksa; server berhenti selama penyalinan. Kalau gagal, semuanya kembali seperti semula.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    listOf(false to "Sekarang", true to "Otomatis saat disk ini dicolok lagi").forEach { (value, text) ->
                        Row(
                            Modifier.fillMaxWidth().clickable { auto = value }.padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = auto == value, onClick = { auto = value })
                            Text(text)
                        }
                    }
                    Row(
                        Modifier.fillMaxWidth().clickable { wipe = !wipe }.padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(checked = wipe, onCheckedChange = { wipe = it })
                        Text("Kosongkan data lama (eMMC) setelah berhasil")
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmMigrate = false
                    scope.launch {
                        try {
                            if (auto) {
                                apiCall { api.setAutoMigrate(AutoMigrateRequest(p.uuid, wipe, p.label ?: p.model ?: label)) }
                                context.toast("Mode otomatis aktif: pemindahan berjalan saat $label dicolok lagi")
                                return@launch
                            }
                            busy = "Memulai pemindahan penyimpanan…"
                            val previousId = runCatching { apiCall { api.storageSetupJob() }.job?.id }.getOrNull() ?: 0
                            apiCall { api.migrateStorage(MigrateRequest(p.uuid, wipe)) }
                            val result = watchMigration(api, previousId) { busy = it }
                            context.toast(result)
                            onChanged()
                            onDismiss()
                        } catch (e: ApiException) {
                            error = e.message
                        } finally {
                            busy = null
                        }
                    }
                }) { Text("Pindahkan") }
            },
            dismissButton = { TextButton(onClick = { confirmMigrate = false }) { Text("Batal") } },
        )
    }
}
