package id.serverpenyimpanan.android.ui.common

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.AutoMode
import androidx.compose.material.icons.filled.Check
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
import id.serverpenyimpanan.android.data.settings.SettingsStore

/** Pilih alamat server yang dipakai (Lokal lebih cepat, Tailscale untuk dari luar rumah). */
@Composable
fun ServerPicker(modifier: Modifier = Modifier) {
    val settings = LocalContext.current.container.settings
    val addresses by settings.serverAddresses.collectAsState()
    val active by settings.serverUrl.collectAsState()
    val auto by settings.serverAutoSwitch.collectAsState()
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
