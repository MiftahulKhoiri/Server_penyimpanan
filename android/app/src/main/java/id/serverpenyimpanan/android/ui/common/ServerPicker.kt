package id.serverpenyimpanan.android.ui.common

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.AutoMode
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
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
    var open by remember { mutableStateOf(false) }
    if (addresses.size < 2) return
    val index = addresses.indexOf(active).coerceAtLeast(0)
    val label = SettingsStore.addressLabel(active ?: addresses.first(), index)
    Box(modifier) {
        AssistChip(
            onClick = { open = true },
            label = { Text("Koneksi: $label" + if (auto) " (otomatis)" else "") },
            leadingIcon = { Icon(if (label == "Tailscale") Icons.Filled.VpnLock else Icons.Filled.Lan, null, Modifier.size(18.dp)) },
            trailingIcon = { Icon(Icons.Filled.ArrowDropDown, null, Modifier.size(18.dp)) },
        )
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            addresses.forEachIndexed { i, url ->
                DropdownMenuItem(
                    text = { Text("${SettingsStore.addressLabel(url, i)} · ${url.substringAfter("://")}") },
                    leadingIcon = { if (url == active) Icon(Icons.Filled.Check, null) },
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

/**
 * Daftar alamat server di Pengaturan: pilih alamat aktif, tambah alamat (mis. Tailscale), hapus alamat,
 * dan sakelar pilih otomatis.
 */
@Composable
fun ServerAddressList(modifier: Modifier = Modifier) {
    val container = LocalContext.current.container
    val settings = container.settings
    val saved by settings.serverAddresses.collectAsState()
    val active by settings.serverUrl.collectAsState()
    val auto by settings.serverAutoSwitch.collectAsState()
    // Pengguna lama mungkin belum punya daftar: alamat aktif selalu ikut ditampilkan.
    val addresses = (saved + listOfNotNull(active)).distinct()
    var adding by remember { mutableStateOf(false) }
    var removing by remember { mutableStateOf<String?>(null) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var status by remember { mutableStateOf<Map<String, Boolean>>(emptyMap()) }
    androidx.compose.runtime.LaunchedEffect(addresses) {
        addresses.forEach { url -> status = status + (url to container.probeServer(url)) }
    }

    androidx.compose.foundation.layout.Column(modifier) {
        addresses.forEachIndexed { i, url ->
            val label = SettingsStore.addressLabel(url, i)
            val online = status[url]
            androidx.compose.material3.ListItem(
                headlineContent = { Text(label + if (url == active) " · dipakai" else "") },
                supportingContent = {
                    Text(
                        url.substringAfter("://") + when (online) {
                            true -> " · terhubung"
                            false -> " · tidak terjangkau"
                            null -> " · mengecek…"
                        },
                    )
                },
                leadingContent = {
                    androidx.compose.material3.RadioButton(selected = url == active, onClick = null)
                },
                trailingContent = {
                    if (addresses.size > 1) {
                        androidx.compose.material3.IconButton(onClick = { removing = url }) {
                            Icon(Icons.Filled.Delete, "Hapus alamat")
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
            headlineContent = { Text("Tambah alamat") },
            supportingContent = { Text("Mis. alamat Tailscale untuk akses dari luar rumah") },
            leadingContent = { Icon(Icons.Filled.Add, null, tint = androidx.compose.material3.MaterialTheme.colorScheme.primary) },
            modifier = Modifier.clickable { adding = true },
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

    if (adding) {
        var input by remember { mutableStateOf("") }
        var error by remember { mutableStateOf<String?>(null) }
        var busy by remember { mutableStateOf(false) }
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { if (!busy) adding = false },
            title = { Text("Tambah alamat server") },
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
                            url in addresses -> error = "Alamat ini sudah ada"
                            else -> {
                                busy = true
                                scope.launch {
                                    val ok = container.probeServer(url)
                                    settings.setServerAddresses(addresses + url)
                                    status = status + (url to ok)
                                    busy = false
                                    adding = false
                                }
                            }
                        }
                    },
                ) { Text(if (busy) "Mengecek…" else "Simpan") }
            },
            dismissButton = {
                androidx.compose.material3.TextButton(enabled = !busy, onClick = { adding = false }) { Text("Batal") }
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
