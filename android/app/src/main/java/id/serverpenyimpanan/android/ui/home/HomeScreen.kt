package id.serverpenyimpanan.android.ui.home

import androidx.compose.foundation.background
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.runtime.LaunchedEffect
import id.serverpenyimpanan.android.ui.account.AvatarImage
import id.serverpenyimpanan.android.data.api.UserOut
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.filled.Android
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.Audiotrack
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Eject
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.Usb
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import coil3.compose.AsyncImage
import id.serverpenyimpanan.android.AppContainer
import id.serverpenyimpanan.android.container
import id.serverpenyimpanan.android.data.api.BackupJobOut
import id.serverpenyimpanan.android.data.api.CategoryOut
import id.serverpenyimpanan.android.data.api.CpuInfo
import id.serverpenyimpanan.android.data.api.ExternalDisk
import id.serverpenyimpanan.android.data.api.FileOut
import id.serverpenyimpanan.android.data.api.StorageStatusOut
import id.serverpenyimpanan.android.data.api.apiCall
import id.serverpenyimpanan.android.ui.account.CpuCard
import id.serverpenyimpanan.android.ui.common.appViewModel
import id.serverpenyimpanan.android.ui.common.formatBytes
import id.serverpenyimpanan.android.ui.common.toast
import id.serverpenyimpanan.android.ui.external.ejectExternalDisk
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

/** Gaya ikon tiap kategori, mirip "File Saya" di HP. */
data class CategoryStyle(val icon: ImageVector, val color: Color)

fun categoryStyle(key: String): CategoryStyle = when (key) {
    "image" -> CategoryStyle(Icons.Filled.Image, Color(0xFF7C4DFF))
    "video" -> CategoryStyle(Icons.Filled.Movie, Color(0xFFE53935))
    "audio" -> CategoryStyle(Icons.Filled.Audiotrack, Color(0xFFFF8F00))
    "document" -> CategoryStyle(Icons.Filled.Description, Color(0xFF1E88E5))
    "recent" -> CategoryStyle(Icons.Filled.Schedule, Color(0xFF00897B))
    "apk" -> CategoryStyle(Icons.Filled.Android, Color(0xFF43A047))
    "archive" -> CategoryStyle(Icons.Filled.Archive, Color(0xFF6D4C41))
    "favorite" -> CategoryStyle(Icons.Filled.Star, Color(0xFFFDD835))
    else -> CategoryStyle(Icons.AutoMirrored.Filled.InsertDriveFile, Color(0xFF757575))
}

class HomeViewModel(private val app: AppContainer) : ViewModel() {
    val isAdmin: Boolean = app.tokens.session.value?.isAdmin == true
    var refreshing by mutableStateOf(false)
        private set
    var storage by mutableStateOf<StorageStatusOut?>(null)
        private set
    var cpu by mutableStateOf<CpuInfo?>(null)
        private set
    var memory by mutableStateOf<id.serverpenyimpanan.android.data.api.MemoryInfo?>(null)
        private set
    var categories by mutableStateOf<List<CategoryOut>>(emptyList())
        private set
    var disks by mutableStateOf<List<ExternalDisk>>(emptyList())
        private set
    var recent by mutableStateOf<List<FileOut>>(emptyList())
        private set
    var lastBackup by mutableStateOf<BackupJobOut?>(null)
        private set
    var ejecting by mutableStateOf<String?>(null)
        private set
    var me by mutableStateOf<UserOut?>(null)
        private set
    var query by mutableStateOf("")
        private set
    var suggestions by mutableStateOf<List<FileOut>>(emptyList())
        private set
    private var suggestJob: kotlinx.coroutines.Job? = null

    /** Saran saat mengetik (jeda 300 ms agar tidak memanggil server tiap huruf). */
    fun onQuery(text: String) {
        query = text
        suggestJob?.cancel()
        if (text.isBlank()) {
            suggestions = emptyList()
            return
        }
        suggestJob = viewModelScope.launch {
            kotlinx.coroutines.delay(300)
            suggestions = runCatching { apiCall { app.client().api.suggestFiles(text.trim(), 8) }.items }.getOrDefault(emptyList())
        }
    }

    init { refresh() }

    fun refresh() {
        refreshing = true
        viewModelScope.launch {
            val api = app.client().api
            val m = async { runCatching { apiCall { api.me() } } }
            val s = async { runCatching { apiCall { api.storageStatus() } } }
            val c = async { runCatching { apiCall { api.categories() }.items } }
            val r = async { runCatching { apiCall { api.listFiles(category = "recent", sort = "updated_at", order = "desc", pageSize = 10) }.items } }
            val st = if (isAdmin) async { runCatching { apiCall { api.systemStatus() } } } else null
            val d = if (isAdmin) async { runCatching { apiCall { api.externalDisks() }.items } } else null
            val b = if (isAdmin) async { runCatching { apiCall { api.backups(pageSize = 1) }.items.firstOrNull() } } else null
            val storageResult = s.await()
            storage = storageResult.getOrNull()
            app.settings.serverUrl.value?.let { app.markServer(it, storageResult.isSuccess) }
            categories = c.await().getOrDefault(categories)
            recent = r.await().getOrDefault(recent)
            val status = st?.await()?.getOrNull()
            cpu = status?.cpu
            memory = status?.memory
            disks = d?.await()?.getOrNull() ?: emptyList()
            lastBackup = b?.await()?.getOrNull()
            me = m.await().getOrNull() ?: me
            refreshing = false
        }
    }

    /** Pembaruan real-time (tiap 3 detik selama Beranda terbuka): hanya data ringan yang berubah cepat. */
    suspend fun live() {
        val api = runCatching { app.client().api }.getOrNull() ?: return
        coroutineScope {
            val s = async { runCatching { apiCall { api.storageStatus() } } }
            val st = if (isAdmin) async { runCatching { apiCall { api.systemStatus() } } } else null
            val d = if (isAdmin) async { runCatching { apiCall { api.externalDisks() }.items } } else null
            val storageResult = s.await()
            storageResult.getOrNull()?.let { storage = it }
            app.settings.serverUrl.value?.let { app.markServer(it, storageResult.isSuccess) }
            st?.await()?.getOrNull()?.let { cpu = it.cpu; memory = it.memory }
            d?.await()?.getOrNull()?.let { disks = it }
        }
    }

    fun eject(disk: ExternalDisk, onDone: (String) -> Unit) {
        ejecting = disk.id
        viewModelScope.launch {
            val (_, msg) = ejectExternalDisk(app, disk.id, disk.label)
            ejecting = null
            onDone(msg)
            refresh()
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    onOpenProfile: () -> Unit,
    onSearchAll: (String) -> Unit,
    onOpenPhone: () -> Unit,
    onOpenServerFiles: () -> Unit,
    onOpenExternal: () -> Unit,
    onOpenCategory: (key: String, title: String) -> Unit,
    onOpenFile: (FileOut) -> Unit,
    onOpenExternalDisk: (id: String, label: String) -> Unit,
) {
    val vm = appViewModel(key = "home") { HomeViewModel(it) }
    val context = LocalContext.current
    val client = context.container.client()
    var ejectAsk by remember { mutableStateOf<ExternalDisk?>(null) }
    // Muat ulang saat kembali ke Beranda (mis. setelah ganti foto/nama profil).
    LaunchedEffect(Unit) { if (vm.me != null) vm.refresh() }
    // Real-time: kapasitas, CPU, RAM, suhu, Disk USB diperbarui tiap 3 detik selama Beranda terbuka.
    id.serverpenyimpanan.android.ui.common.LiveRefresh { vm.live() }

    Scaffold(topBar = { TopAppBar(title = { Text("Beranda") }) }) { padding ->
        PullToRefreshBox(
            isRefreshing = vm.refreshing,
            onRefresh = vm::refresh,
            modifier = Modifier.padding(padding).fillMaxSize(),
        ) {
            LazyColumn(Modifier.fillMaxSize()) {
                item {
                    val user = vm.me
                    ListItem(
                        headlineContent = {
                            Text(
                                user?.let { "Halo, ${it.shownName}" } ?: "Halo",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.SemiBold,
                            )
                        },
                        supportingContent = {
                            Text(user?.let { "@${it.username} · ${if (it.isAdmin) "Administrator" else "Pengguna"}" } ?: "")
                        },
                        leadingContent = { AvatarImage(user, 52.dp) },
                        trailingContent = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Profil") },
                        modifier = Modifier.clickable(onClick = onOpenProfile),
                    )
                }
                item {
                    OutlinedTextField(
                        value = vm.query,
                        onValueChange = vm::onQuery,
                        placeholder = { Text("Cari file di server…") },
                        leadingIcon = { Icon(Icons.Filled.Search, null) },
                        trailingIcon = {
                            if (vm.query.isNotEmpty()) IconButton(onClick = { vm.onQuery("") }) { Icon(Icons.Filled.Close, "Hapus") }
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(28.dp),
                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Search),
                        keyboardActions = androidx.compose.foundation.text.KeyboardActions(onSearch = { if (vm.query.isNotBlank()) onSearchAll(vm.query.trim()) }),
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                    )
                }
                if (vm.query.isNotBlank()) {
                    items(vm.suggestions, key = { "s-" + it.id }) { file ->
                        ListItem(
                            headlineContent = { Text(file.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            supportingContent = { Text(formatBytes(file.sizeBytes)) },
                            leadingContent = {
                                val style = categoryStyle(file.mediaType)
                                Icon(style.icon, null, tint = style.color)
                            },
                            modifier = Modifier.clickable { onOpenFile(file) },
                        )
                    }
                    item {
                        TextButton(onClick = { onSearchAll(vm.query.trim()) }, modifier = Modifier.padding(horizontal = 8.dp)) {
                            Text(if (vm.suggestions.isEmpty()) "Tidak ada saran · cari semua \"${vm.query.trim()}\"" else "Lihat semua hasil")
                        }
                    }
                }
                item { id.serverpenyimpanan.android.ui.common.ServerPicker(Modifier.padding(horizontal = 16.dp)) }
                item { StorageCard(vm.storage, id.serverpenyimpanan.android.ui.common.rememberServerOnline()) }
                vm.cpu?.let { cpu -> item { CpuCard(cpu, vm.memory) } }

                item { SectionTitle("Sumber file") }
                item {
                    Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        SourceCard(Icons.Filled.Cloud, "Server", "File tersimpan", MaterialTheme.colorScheme.primary, Modifier.weight(1f), onOpenServerFiles)
                        SourceCard(Icons.Filled.PhoneAndroid, "HP", "File di ponsel", Color(0xFF43A047), Modifier.weight(1f), onOpenPhone)
                        if (vm.isAdmin) {
                            SourceCard(Icons.Filled.Usb, "Disk USB", "${vm.disks.size} tercolok", Color(0xFF8E24AA), Modifier.weight(1f), onOpenExternal)
                        }
                    }
                }
                item { SectionTitle("Kategori") }
                item {
                    val cats = vm.categories
                    Column(Modifier.padding(horizontal = 12.dp)) {
                        cats.chunked(4).forEach { row ->
                            Row(Modifier.fillMaxWidth()) {
                                row.forEach { cat ->
                                    CategoryTile(cat, Modifier.weight(1f)) { onOpenCategory(cat.key, cat.label) }
                                }
                                repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
                            }
                        }
                    }
                }

                if (vm.isAdmin) {
                    item { SectionTitle("Disk eksternal") }
                    if (vm.disks.isEmpty()) {
                        item {
                            Text(
                                "Tidak ada HDD/SSD yang tercolok.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.outline,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                            )
                        }
                    }
                    items(vm.disks, key = { "disk-${it.id}" }) { disk ->
                        val total = disk.totalBytes
                        val free = disk.freeBytes
                        ListItem(
                            headlineContent = { Text(disk.label) },
                            supportingContent = {
                                Text(
                                    if (total != null && free != null) "${formatBytes(free)} kosong dari ${formatBytes(total)}" else (disk.filesystem ?: ""),
                                )
                            },
                            leadingContent = { Icon(Icons.Filled.Usb, null, tint = MaterialTheme.colorScheme.primary) },
                            trailingContent = {
                                TextButton(enabled = vm.ejecting == null, onClick = { ejectAsk = disk }) {
                                    Icon(Icons.Filled.Eject, null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text(if (vm.ejecting == disk.id) "Melepas…" else "Lepas")
                                }
                            },
                            modifier = Modifier.clickable { onOpenExternalDisk(disk.id, disk.label) },
                        )
                    }
                }

                if (vm.recent.isNotEmpty()) {
                    item { SectionTitle("Terbaru") }
                    item {
                        LazyRow(
                            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            items(vm.recent, key = { it.id }) { file ->
                                Column(Modifier.width(96.dp).clickable { onOpenFile(file) }) {
                                    Box(
                                        Modifier.size(96.dp).clip(RoundedCornerShape(12.dp))
                                            .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        val style = categoryStyle(file.mediaType)
                                        Icon(style.icon, null, tint = style.color, modifier = Modifier.size(36.dp))
                                        if (file.canThumbnail && file.hasThumbnail) {
                                            AsyncImage(
                                                model = client.thumbnailUrl(file.id),
                                                contentDescription = null,
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier.fillMaxSize(),
                                            )
                                        }
                                    }
                                    Text(
                                        file.name,
                                        style = MaterialTheme.typography.labelSmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.padding(top = 4.dp),
                                    )
                                }
                            }
                        }
                    }
                }

                if (vm.isAdmin) {
                    item { SectionTitle("Backup") }
                    item { BackupRow(vm.lastBackup, vm.storage?.backup?.available == true) }
                }
                item { Spacer(Modifier.height(24.dp)) }
            }
        }
    }

    ejectAsk?.let { disk ->
        AlertDialog(
            onDismissRequest = { ejectAsk = null },
            icon = { Icon(Icons.Filled.Eject, null) },
            title = { Text("Lepas dengan aman?") },
            text = { Text("Semua data akan ditulis ke \"${disk.label}\" lalu disk dilepas. Cabut kabel setelah muncul pesan aman dicabut.") },
            confirmButton = {
                TextButton(onClick = {
                    ejectAsk = null
                    vm.eject(disk) { context.toast(it) }
                }) { Text("Lepas") }
            },
            dismissButton = { TextButton(onClick = { ejectAsk = null }) { Text("Batal") } },
        )
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 20.dp, bottom = 8.dp),
    )
}

@Composable
private fun StorageCard(s: StorageStatusOut?, online: Boolean?) {
    Card(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Storage, null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
                Text(
                    "Penyimpanan server",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.weight(1f).padding(start = 8.dp),
                )
                val label = when (online) {
                    true -> "Online"
                    false -> "Offline"
                    null -> "…"
                }
                id.serverpenyimpanan.android.ui.common.ServerStatusDot(online, size = 8.dp)
                Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.padding(start = 6.dp))
            }
            val p = s?.primary
            val total = p?.totalBytes
            val free = p?.freeBytes
            if (total != null && free != null && total > 0) {
                Spacer(Modifier.height(12.dp))
                Text(
                    "${formatBytes(total - free)} terpakai dari ${formatBytes(total)}",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                )
                Spacer(Modifier.height(8.dp))
                LinearProgressIndicator(
                    progress = { ((total - free).toFloat() / total).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)),
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    "${formatBytes(free)} kosong · file Anda ${formatBytes(s?.usage?.usedBytes ?: 0)} (${s?.usage?.fileCount ?: 0} file)",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                )
            } else if (online == false) {
                Text("Server tidak bisa dihubungi", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 8.dp))
            }
        }
    }
}

@Composable
private fun CategoryTile(cat: CategoryOut, modifier: Modifier, onClick: () -> Unit) {
    val style = categoryStyle(cat.key)
    Column(
        modifier.clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick).padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.size(48.dp).clip(CircleShape).background(style.color.copy(alpha = 0.15f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(style.icon, null, tint = style.color, modifier = Modifier.size(26.dp))
        }
        Text(
            cat.label.substringBefore(" ("),
            style = MaterialTheme.typography.labelMedium,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 6.dp),
        )
        Text("${cat.count}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
    }
}

@Composable
private fun BackupRow(job: BackupJobOut?, hddReady: Boolean) {
    val text = when {
        job != null -> {
            val status = when (job.status) {
                "completed" -> "berhasil"
                "failed" -> "gagal"
                "running" -> "sedang berjalan"
                else -> job.status
            }
            "Terakhir: $status · ${(job.finishedAt ?: job.createdAt).take(16).replace('T', ' ')} · ${job.filesCopied} file disalin"
        }
        !hddReady -> "Belum ada HDD backup terpasang"
        else -> "Belum pernah backup"
    }
    ListItem(
        headlineContent = { Text(text) },
        leadingContent = { Icon(Icons.Filled.Backup, null, tint = MaterialTheme.colorScheme.primary) },
    )
}


@Composable
private fun SourceCard(icon: ImageVector, title: String, subtitle: String, color: Color, modifier: Modifier, onClick: () -> Unit) {
    Card(
        modifier = modifier.clickable(onClick = onClick),
        colors = CardDefaults.cardColors(containerColor = color.copy(alpha = 0.10f)),
    ) {
        Column(Modifier.padding(12.dp)) {
            Icon(icon, null, tint = color, modifier = Modifier.size(28.dp))
            Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 6.dp))
            Text(subtitle, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline, maxLines = 1)
        }
    }
}
