package id.serverpenyimpanan.android.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.draw.clip
import androidx.lifecycle.repeatOnLifecycle
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.AutoMode
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Lan
import androidx.compose.material.icons.filled.VpnLock
import androidx.compose.material3.AssistChip
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import id.serverpenyimpanan.android.container
import kotlinx.coroutines.launch
import id.serverpenyimpanan.android.data.settings.SettingsStore

/** Pilih alamat server yang dipakai (Lokal lebih cepat, Tailscale untuk dari luar rumah). */
@Composable
fun ServerPicker(modifier: Modifier = Modifier) {
    val settings = LocalContext.current.container.settings
    val saved by settings.serverAddresses.collectAsState()
    val active by settings.serverUrl.collectAsState()
    val auto by settings.serverAutoSwitch.collectAsState()
    val addresses = (saved + listOfNotNull(active)).distinct()
    val status by LocalContext.current.container.serverStatus.collectAsState()
    var open by remember { mutableStateOf(false) }
    if (addresses.size < 2) return
    val index = addresses.indexOf(active).coerceAtLeast(0)
    val label = SettingsStore.addressLabel(active ?: addresses.first(), index)
    Box(modifier) {
        AssistChip(
            onClick = { open = true },
            label = {
                androidx.compose.foundation.layout.Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    ServerStatusDot(active?.let { status[it] }, size = 8.dp)
                    Text("Koneksi: $label" + if (auto) " (otomatis)" else "", Modifier.padding(start = 6.dp))
                }
            },
            leadingIcon = { Icon(if (label == "Tailscale") Icons.Filled.VpnLock else Icons.Filled.Lan, null, Modifier.size(18.dp)) },
            trailingIcon = { Icon(Icons.Filled.ArrowDropDown, null, Modifier.size(18.dp)) },
        )
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            addresses.forEachIndexed { i, url ->
                DropdownMenuItem(
                    text = { Text("${SettingsStore.addressLabel(url, i)} · ${url.substringAfter("://")}") },
                    leadingIcon = { if (url == active) Icon(Icons.Filled.Check, null) else ServerStatusDot(status[url], size = 8.dp) },
                    onClick = {
                        open = false
                        settings.setServerAutoSwitch(false)
                        if (url != active) settings.setServerUrl(url)
                    },
                )
            }
            HorizontalDivider()
            DropdownMenuItem(
                text = { Text("Pilih otomatis") },
                leadingIcon = { Icon(Icons.Filled.AutoMode, null) },
                trailingIcon = { Switch(checked = auto, onCheckedChange = null) },
                onClick = { settings.setServerAutoSwitch(!auto) },
            )
        }
    }
}

/** Titik status server: hijau = hidup, merah = mati, abu-abu = sedang dicek. */
@Composable
fun ServerStatusDot(online: Boolean?, modifier: Modifier = Modifier, size: androidx.compose.ui.unit.Dp = 10.dp) {
    val color = when (online) {
        true -> ServerOnlineColor
        false -> androidx.compose.material3.MaterialTheme.colorScheme.error
        null -> androidx.compose.material3.MaterialTheme.colorScheme.outline
    }
    Box(
        modifier.size(size)
            .clip(androidx.compose.foundation.shape.CircleShape)
            .background(color),
    )
}

val ServerOnlineColor = androidx.compose.ui.graphics.Color(0xFF2E9E6A)

/** Status server yang sedang dipakai (null = belum dicek). */
@Composable
fun rememberServerOnline(): Boolean? {
    val container = LocalContext.current.container
    val active by container.settings.serverUrl.collectAsState()
    val status by container.serverStatus.collectAsState()
    return active?.let { status[it] }
}

/**
 * Cek berkala alamat [addresses] selama layar terlihat (aplikasi di depan), tiap [periodMs].
 * Dipakai di navigasi utama (alamat aktif) dan di daftar alamat Pengaturan (semua alamat).
 */
@Composable
fun ServerStatusPoller(addresses: List<String>, periodMs: Long = 30_000) {
    val container = LocalContext.current.container
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    androidx.compose.runtime.LaunchedEffect(addresses, lifecycle) {
        lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.STARTED) {
            while (true) {
                container.refreshServerStatus(addresses)
                kotlinx.coroutines.delay(periodMs)
            }
        }
    }
}

/** Pita merah "Server tidak terjangkau" untuk semua layar utama; tidak tampil saat server hidup. */
@Composable
fun ServerOfflineBanner(modifier: Modifier = Modifier) {
    val container = LocalContext.current.container
    val online = rememberServerOnline()
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var checking by remember { mutableStateOf(false) }
    if (online != false) return
    androidx.compose.material3.Surface(
        modifier = modifier.fillMaxWidth(),
        color = androidx.compose.material3.MaterialTheme.colorScheme.errorContainer,
    ) {
        androidx.compose.foundation.layout.Row(
            Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
        ) {
            ServerStatusDot(false)
            Text(
                "Server tidak terjangkau",
                style = androidx.compose.material3.MaterialTheme.typography.labelLarge,
                color = androidx.compose.material3.MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.weight(1f).padding(start = 8.dp),
            )
            androidx.compose.material3.TextButton(
                enabled = !checking,
                onClick = {
                    checking = true
                    scope.launch {
                        container.autoSelectServer(force = true)
                        container.refreshServerStatus()
                        checking = false
                    }
                },
            ) { Text(if (checking) "Mengecek…" else "Coba lagi") }
        }
    }
}

/**
 * Daftar alamat server di Pengaturan: pilih alamat aktif, tambah, ubah, dan hapus alamat,
 * titik hidup/mati per alamat (dicek tiap 15 detik, bisa disegarkan), dan sakelar pilih otomatis.
 */
@Composable
fun ServerAddressList(modifier: Modifier = Modifier) {
    val container = LocalContext.current.container
    val settings = container.settings
    val saved by settings.serverAddresses.collectAsState()
    val active by settings.serverUrl.collectAsState()
    val auto by settings.serverAutoSwitch.collectAsState()
    val status by container.serverStatus.collectAsState()
    // Pengguna lama mungkin belum punya daftar: alamat aktif selalu ikut ditampilkan.
    val addresses = (saved + listOfNotNull(active)).distinct()
    // null = tidak ada dialog; "" = tambah alamat baru; selain itu = alamat yang sedang diubah.
    var editing by remember { mutableStateOf<String?>(null) }
    var removing by remember { mutableStateOf<String?>(null) }
    var refreshing by remember { mutableStateOf(false) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    ServerStatusPoller(addresses, periodMs = 15_000)

    androidx.compose.foundation.layout.Column(modifier) {
        addresses.forEachIndexed { i, url ->
            val label = SettingsStore.addressLabel(url, i)
            val online = status[url]
            androidx.compose.material3.ListItem(
                headlineContent = {
                    androidx.compose.foundation.layout.Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        ServerStatusDot(online)
                        Text(
                            label + if (url == active) " · dipakai" else "",
                            modifier = Modifier.padding(start = 8.dp),
                        )
                    }
                },
                supportingContent = {
                    Text(
                        url.substringAfter("://") + when (online) {
                            true -> " · hidup"
                            false -> " · mati / tidak terjangkau"
                            null -> " · mengecek…"
                        },
                    )
                },
                leadingContent = {
                    androidx.compose.material3.RadioButton(selected = url == active, onClick = null)
                },
                trailingContent = {
                    androidx.compose.foundation.layout.Row {
                        androidx.compose.material3.IconButton(onClick = { editing = url }) {
                            Icon(Icons.Filled.Edit, "Ubah alamat")
                        }
                        if (addresses.size > 1) {
                            androidx.compose.material3.IconButton(onClick = { removing = url }) {
                                Icon(Icons.Filled.Delete, "Hapus alamat")
                            }
                        }
                    }
                },
                modifier = Modifier.clickable {
                    settings.setServerAddresses(addresses)
                    settings.setServerAutoSwitch(false)
                    if (url != active) settings.setServerUrl(url)
                },
            )
        }
        androidx.compose.material3.ListItem(
            headlineContent = { Text(if (refreshing) "Mengecek semua alamat…" else "Cek ulang sekarang") },
            supportingContent = { Text("Status dicek otomatis tiap 15 detik") },
            leadingContent = { Icon(Icons.Filled.Refresh, null) },
            modifier = Modifier.clickable(enabled = !refreshing) {
                refreshing = true
                scope.launch {
                    container.refreshServerStatus(addresses)
                    refreshing = false
                }
            },
        )
        androidx.compose.material3.ListItem(
            headlineContent = { Text("Tambah alamat") },
            supportingContent = { Text("Mis. alamat Tailscale untuk akses dari luar rumah") },
            leadingContent = { Icon(Icons.Filled.Add, null, tint = androidx.compose.material3.MaterialTheme.colorScheme.primary) },
            modifier = Modifier.clickable { editing = "" },
        )
        if (addresses.size > 1) {
            androidx.compose.material3.ListItem(
                headlineContent = { Text("Pilih otomatis") },
                supportingContent = { Text("Pakai alamat pertama yang terjangkau saat aplikasi dibuka") },
                leadingContent = { Icon(Icons.Filled.AutoMode, null) },
                trailingContent = { Switch(checked = auto, onCheckedChange = null) },
                modifier = Modifier.clickable { settings.setServerAutoSwitch(!auto) },
            )
        }
    }

    editing?.let { original ->
        val isNew = original.isEmpty()
        var input by remember(original) { mutableStateOf(
            // http biasa ditampilkan ringkas; https dibiarkan lengkap supaya skemanya tidak hilang.
            if (original.startsWith("http://")) original.removePrefix("http://").removeSuffix(":8000") else original,
        ) }
        var error by remember(original) { mutableStateOf<String?>(null) }
        var busy by remember(original) { mutableStateOf(false) }
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { if (!busy) editing = null },
            title = { Text(if (isNew) "Tambah alamat server" else "Ubah alamat server") },
            text = {
                androidx.compose.foundation.layout.Column {
                    androidx.compose.material3.OutlinedTextField(
                        value = input,
                        onValueChange = { input = it; error = null },
                        label = { Text("IP atau alamat") },
                        placeholder = { Text("100.105.74.106 atau stb.xxx.ts.net") },
                        singleLine = true,
                        isError = error != null,
                        supportingText = { Text(error ?: "Port 8000 ditambahkan otomatis") },
                    )
                }
            },
            confirmButton = {
                androidx.compose.material3.TextButton(
                    enabled = !busy && input.isNotBlank(),
                    onClick = {
                        val url = SettingsStore.normalizeServerUrl(input)
                        when {
                            url == null -> error = "Alamat tidak valid"
                            url == original -> editing = null
                            url in addresses -> error = "Alamat ini sudah ada"
                            else -> {
                                busy = true
                                scope.launch {
                                    val ok = container.probeServer(url)
                                    container.markServer(url, ok)
                                    if (isNew) {
                                        settings.setServerAddresses(addresses + url)
                                    } else {
                                        // Ganti di posisi yang sama supaya urutan prioritas tetap.
                                        settings.setServerAddresses(addresses.map { if (it == original) url else it })
                                        if (original == active) settings.setServerUrl(url)
                                    }
                                    busy = false
                                    editing = null
                                }
                            }
                        }
                    },
                ) { Text(if (busy) "Mengecek…" else "Simpan") }
            },
            dismissButton = {
                androidx.compose.material3.TextButton(enabled = !busy, onClick = { editing = null }) { Text("Batal") }
            },
        )
    }

    removing?.let { url ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { removing = null },
            title = { Text("Hapus alamat?") },
            text = { Text(url.substringAfter("://")) },
            confirmButton = {
                androidx.compose.material3.TextButton(onClick = {
                    val rest = addresses - url
                    settings.setServerAddresses(rest)
                    if (url == active) rest.firstOrNull()?.let { settings.setServerUrl(it) }
                    removing = null
                }) { Text("Hapus") }
            },
            dismissButton = { androidx.compose.material3.TextButton(onClick = { removing = null }) { Text("Batal") } },
        )
    }
}
