package id.serverpenyimpanan.android.ui.external

import androidx.compose.runtime.collectAsState
import androidx.compose.material.icons.filled.Search
import id.serverpenyimpanan.android.data.api.ExternalMoveRequest
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.automirrored.filled.DriveFileMove
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.Close
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.filled.Audiotrack
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DriveFileRenameOutline
import androidx.compose.material.icons.filled.Eject
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material.icons.filled.Usb
import androidx.compose.material.icons.filled.UsbOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import coil3.compose.AsyncImage
import id.serverpenyimpanan.android.AppContainer
import id.serverpenyimpanan.android.container
import id.serverpenyimpanan.android.data.api.ApiException
import id.serverpenyimpanan.android.data.api.ExternalDisk
import id.serverpenyimpanan.android.data.api.ExternalEntry
import id.serverpenyimpanan.android.data.api.ExternalFolderCreate
import id.serverpenyimpanan.android.data.api.ExternalImportRequest
import id.serverpenyimpanan.android.data.api.ExternalPathRequest
import id.serverpenyimpanan.android.data.api.ExternalRenameRequest
import id.serverpenyimpanan.android.data.api.apiCall
import id.serverpenyimpanan.android.ui.common.EmptyBox
import id.serverpenyimpanan.android.ui.common.ErrorBox
import id.serverpenyimpanan.android.ui.common.Load
import id.serverpenyimpanan.android.ui.common.LoadingBox
import id.serverpenyimpanan.android.ui.common.appViewModel
import id.serverpenyimpanan.android.ui.common.formatBytes
import id.serverpenyimpanan.android.ui.common.toast
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody
import okio.BufferedSink
import okio.source

private val OCTET = "application/octet-stream".toMediaType()

/** Isi file dari Uri dikirim apa adanya (streaming, tidak dimuat utuh ke RAM). */
private class UriRequestBody(private val context: Context, private val uri: Uri, private val length: Long) : RequestBody() {
    override fun contentType(): MediaType = OCTET
    override fun contentLength(): Long = length
    override fun writeTo(sink: BufferedSink) {
        val input = context.contentResolver.openInputStream(uri) ?: error("File tidak bisa dibuka")
        input.source().use { sink.writeAll(it) }
    }
}

private fun queryNameAndSize(context: Context, uri: Uri): Pair<String, Long>? {
    context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
        if (c.moveToFirst()) {
            val name = c.getString(0) ?: return null
            val size = if (c.isNull(1)) -1L else c.getLong(1)
            if (size >= 0) return name to size
        }
    }
    return null
}

/** Lepas dengan aman lewat server. Mengembalikan pesan untuk pengguna. */
suspend fun ejectExternalDisk(app: AppContainer, diskId: String, label: String): Pair<Boolean, String> = try {
    apiCall { app.client().api.externalEject(diskId) }
    true to "\"$label\" sudah aman dicabut"
} catch (e: ApiException) {
    false to (e.message ?: "Gagal melepas disk")
}

/** Disk eksternal: daftar disk (disk == null) atau isi satu folder di disk. Baca, tulis, hapus. */
class ExternalViewModel(private val app: AppContainer, val disk: String?, val path: String) : ViewModel() {
    var disks by mutableStateOf<Load<List<ExternalDisk>>>(Load.Loading)
        private set
    var entries by mutableStateOf<Load<List<ExternalEntry>>>(Load.Loading)
        private set
    var refreshing by mutableStateOf(false)
        private set
    /** Teks proses yang sedang berjalan (mis. "Mengunggah a.jpg"), null = tidak ada. */
    var busy by mutableStateOf<String?>(null)
        private set
    var readOnly by mutableStateOf(false)
        private set

    init { refresh() }

    fun refresh() {
        refreshing = true
        viewModelScope.launch {
            val api = app.client().api
            if (disk == null) {
                disks = try { Load.Ready(apiCall { api.externalDisks() }.items) } catch (e: ApiException) { Load.Failed(e) }
            } else {
                entries = try {
                    val out = apiCall { api.externalEntries(disk, path) }
                    readOnly = out.disk.readOnly
                    Load.Ready(out.items)
                } catch (e: ApiException) {
                    Load.Failed(e)
                }
            }
            refreshing = false
        }
    }

    private fun launchOp(label: String, onDone: (String) -> Unit, block: suspend () -> String) {
        busy = label
        viewModelScope.launch {
            val msg = try { block() } catch (e: ApiException) { e.message ?: "Gagal" } catch (e: Exception) { e.message ?: "Gagal" }
            busy = null
            onDone(msg)
            refresh()
        }
    }

    fun importToServer(entry: ExternalEntry, onDone: (String) -> Unit) {
        val d = disk ?: return
        launchOp("Menyalin ${entry.name} ke server", onDone) {
            val out = apiCall { app.client().transferApi.importExternal(d, ExternalImportRequest(entry.path)) }
            "Disalin ke server sebagai \"${out.name}\""
        }
    }

    fun createFolder(name: String, onDone: (String) -> Unit) {
        val d = disk ?: return
        launchOp("Membuat folder", onDone) {
            apiCall { app.client().api.externalCreateFolder(d, ExternalFolderCreate(path, name.trim())) }
            "Folder \"${name.trim()}\" dibuat"
        }
    }

    fun rename(entry: ExternalEntry, newName: String, onDone: (String) -> Unit) {
        val d = disk ?: return
        launchOp("Mengganti nama", onDone) {
            apiCall { app.client().api.externalRename(d, ExternalRenameRequest(entry.path, newName.trim())) }
            "Nama diganti"
        }
    }

    fun delete(entry: ExternalEntry, onDone: (String) -> Unit) {
        val d = disk ?: return
        launchOp("Menghapus ${entry.name}", onDone) {
            apiCall { app.client().api.externalDelete(d, ExternalPathRequest(entry.path)) }
            "\"${entry.name}\" dihapus dari disk"
        }
    }

    fun upload(uris: List<Uri>, context: Context, onDone: (String) -> Unit) {
        val d = disk ?: return
        val ctx = context.applicationContext
        launchOp("Mengunggah ${uris.size} file ke disk", onDone) {
            var ok = 0
            var lastError: String? = null
            for (uri in uris) {
                val info = withContext(Dispatchers.IO) { queryNameAndSize(ctx, uri) }
                if (info == null) { lastError = "Ukuran file tidak diketahui"; continue }
                busy = "Mengunggah ${info.first}"
                try {
                    apiCall { app.client().transferApi.externalUpload(d, info.first, path, UriRequestBody(ctx, uri, info.second)) }
                    ok++
                } catch (e: ApiException) {
                    lastError = e.message
                }
            }
            if (lastError == null) "$ok file diunggah ke disk" else "$ok dari ${uris.size} file diunggah. $lastError"
        }
    }

    // ---------- tandai banyak (sama seperti mode tandai di Berkas) ----------
    var selected by mutableStateOf<Set<String>>(emptySet())
        private set
    var selectMode by mutableStateOf(false)
        private set

    fun startSelect(path: String) { selectMode = true; selected = setOf(path) }
    fun toggle(path: String) { selected = if (path in selected) selected - path else selected + path }
    fun clearSelection() { selectMode = false; selected = emptySet() }
    fun selectAll(visible: List<ExternalEntry>) { selected = visible.map { it.path }.toSet() }
    private fun selectedEntries(): List<ExternalEntry> =
        (entries as? Load.Ready)?.data?.filter { it.path in selected }.orEmpty()

    /** Jalankan [op] untuk tiap item bertanda; ringkasan berhasil/gagal di akhir. */
    private fun bulk(verb: String, items: List<ExternalEntry>, onDone: (String) -> Unit, op: suspend (ExternalEntry) -> Unit) {
        clearSelection()
        launchOp("$verb ${items.size} item", onDone) {
            var ok = 0
            var lastError: String? = null
            items.forEachIndexed { i, entry ->
                busy = "$verb ${entry.name} (${i + 1}/${items.size})"
                try {
                    op(entry)
                    ok++
                } catch (e: ApiException) {
                    lastError = e.message
                }
            }
            if (lastError == null) "$ok item selesai" else "$ok dari ${items.size} item selesai. $lastError"
        }
    }

    fun deleteSelected(onDone: (String) -> Unit) {
        val d = disk ?: return
        bulk("Menghapus", selectedEntries(), onDone) { apiCall { app.client().api.externalDelete(d, ExternalPathRequest(it.path)) } }
    }

    fun moveSelected(target: String, onDone: (String) -> Unit) {
        val d = disk ?: return
        bulk("Memindahkan", selectedEntries(), onDone) { apiCall { app.client().api.externalMove(d, ExternalMoveRequest(it.path, target)) } }
    }

    /** Salin file bertanda ke server; [removeAfter] = pindahkan (hapus dari disk setelah tersalin). Folder dilewati. */
    fun importSelected(removeAfter: Boolean, onDone: (String) -> Unit) {
        val d = disk ?: return
        val files = selectedEntries().filter { !it.isDir }
        bulk(if (removeAfter) "Memindahkan ke server" else "Menyalin ke server", files, onDone) { entry ->
            apiCall { app.client().transferApi.importExternal(d, ExternalImportRequest(entry.path)) }
            if (removeAfter) apiCall { app.client().api.externalDelete(d, ExternalPathRequest(entry.path)) }
        }
    }

    fun eject(diskId: String, label: String, onDone: (Boolean, String) -> Unit) {
        busy = "Melepas $label dengan aman"
        viewModelScope.launch {
            val (ok, msg) = ejectExternalDisk(app, diskId, label)
            busy = null
            onDone(ok, msg)
            if (disk == null) refresh()
        }
    }
}

private fun iconFor(e: ExternalEntry): ImageVector = when {
    e.isDir -> Icons.Filled.Folder
    e.mediaType == "image" -> Icons.Filled.Image
    e.mediaType == "video" -> Icons.Filled.Movie
    e.mediaType == "audio" -> Icons.Filled.Audiotrack
    else -> Icons.AutoMirrored.Filled.InsertDriveFile
}

@Composable
private fun NameDialog(title: String, initial: String, confirm: String, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var text by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { OutlinedTextField(value = text, onValueChange = { text = it }, singleLine = true, label = { Text("Nama") }) },
        confirmButton = { TextButton(enabled = text.isNotBlank(), onClick = { onConfirm(text) }) { Text(confirm) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Batal") } },
    )
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun ExternalScreen(
    disk: String?,
    path: String,
    title: String?,
    onOpenDisk: (disk: String, label: String) -> Unit,
    onOpenFolder: (disk: String, path: String, name: String) -> Unit,
    onOpenPhoto: (url: String, title: String) -> Unit,
    onOpenVideo: (url: String, title: String) -> Unit,
    onBack: () -> Unit,
    onEjected: () -> Unit = onBack,
) {
    val vm = appViewModel(key = "external-${disk ?: ""}-$path") { ExternalViewModel(it, disk, path) }
    val context = LocalContext.current
    val client = context.container.client()
    var menuFor by remember { mutableStateOf<ExternalEntry?>(null) }
    var importAsk by remember { mutableStateOf<ExternalEntry?>(null) }
    var renameFor by remember { mutableStateOf<ExternalEntry?>(null) }
    var deleteFor by remember { mutableStateOf<ExternalEntry?>(null) }
    var newFolder by remember { mutableStateOf(false) }
    var ejectAsk by remember { mutableStateOf<Pair<String, String>?>(null) }
    var manage by remember { mutableStateOf<Pair<String, String>?>(null) }
    var bulkDelete by remember { mutableStateOf(false) }
    val settings = context.container.settings
    val layout by settings.fileLayout.collectAsState()
    val sortKey by settings.fileSort.collectAsState()
    val sort = id.serverpenyimpanan.android.ui.files.SortOption.fromKey(sortKey)
    var searching by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    val visible = remember(vm.entries, sort, query) {
        val list = (vm.entries as? Load.Ready)?.data.orEmpty()
            .filter { query.isBlank() || it.name.contains(query.trim(), ignoreCase = true) }
        id.serverpenyimpanan.android.ui.common.sortLocal(
            list, sort, { it.isDir }, { it.name }, { it.sizeBytes ?: 0L },
            { runCatching { java.time.Instant.parse(it.modifiedAt).toEpochMilli() }.getOrDefault(0L) },
        )
    }
    var bulkMove by remember { mutableStateOf(false) }
    var pickFolder by remember { mutableStateOf(false) }
    androidx.activity.compose.BackHandler(enabled = vm.selectMode || searching) {
        if (vm.selectMode) vm.clearSelection() else { searching = false; query = "" }
    }
    val toast: (String) -> Unit = { context.toast(it) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) vm.upload(uris, context, toast)
    }
    val writable = !vm.readOnly && vm.busy == null

    Scaffold(
        topBar = {
            if (vm.selectMode && disk != null) {
                val n = vm.selected.size
                TopAppBar(
                    title = { Text(if (n == 0) "Ketuk item untuk menandai" else "$n dipilih") },
                    navigationIcon = { IconButton(onClick = vm::clearSelection) { Icon(Icons.Filled.Close, "Batal tandai") } },
                    actions = {
                        IconButton(onClick = { vm.selectAll(visible) }) { Icon(Icons.Filled.SelectAll, "Pilih semua") }
                        IconButton(enabled = n > 0 && vm.busy == null, onClick = { vm.importSelected(false, toast) }) {
                            Icon(Icons.Filled.CloudUpload, "Salin ke server")
                        }
                        IconButton(enabled = n > 0 && vm.busy == null, onClick = { bulkMove = true }) {
                            Icon(Icons.AutoMirrored.Filled.DriveFileMove, "Pindahkan")
                        }
                        IconButton(enabled = n > 0 && writable, onClick = { bulkDelete = true }) {
                            Icon(Icons.Filled.Delete, "Hapus")
                        }
                    },
                )
            } else TopAppBar(
                title = {
                    if (searching && disk != null) {
                        id.serverpenyimpanan.android.ui.common.SearchField(query, { query = it }, "Cari di folder ini")
                    } else {
                        Text(title ?: "Disk eksternal", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Kembali") } },
                actions = {
                    if (disk != null && searching) {
                        IconButton(onClick = { searching = false; query = "" }) { Icon(Icons.Filled.Close, "Tutup pencarian") }
                    } else if (disk != null) {
                        IconButton(onClick = { searching = true }) { Icon(Icons.Filled.Search, "Cari") }
                    }
                    if (disk != null) {
                        id.serverpenyimpanan.android.ui.common.SortButton(sort) { settings.setFileSort(it.name) }
                        id.serverpenyimpanan.android.ui.common.LayoutButton(layout) { settings.setFileLayout(it) }
                    }
                    if (disk != null && !searching) {
                        IconButton(enabled = writable, onClick = { newFolder = true }) { Icon(Icons.Filled.CreateNewFolder, "Folder baru") }
                        IconButton(enabled = writable, onClick = { picker.launch(arrayOf("*/*")) }) { Icon(Icons.Filled.Upload, "Unggah ke disk") }
                        IconButton(enabled = vm.busy == null, onClick = { manage = disk to (title ?: disk) }) {
                            Icon(Icons.Filled.Settings, "Atur disk")
                        }
                        IconButton(enabled = vm.busy == null, onClick = { ejectAsk = disk to (title ?: disk) }) {
                            Icon(Icons.Filled.Eject, "Lepas dengan aman")
                        }
                    }
                },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
        id.serverpenyimpanan.android.ui.phone.SourceBadge(
            Icons.Filled.Usb, "Disk USB", Color(0xFF8E24AA),
            if (disk == null) emptyList() else listOf(
                id.serverpenyimpanan.android.ui.phone.Crumb(disk, if (path.isBlank()) null else ({ onOpenFolder(disk, "", disk) })),
            ) + id.serverpenyimpanan.android.ui.phone.pathCrumbs(path, { p -> onOpenFolder(disk, p, p.substringAfterLast("/")) }),
        )
        Box(Modifier.weight(1f).fillMaxWidth()) {
            PullToRefreshBox(isRefreshing = vm.refreshing, onRefresh = vm::refresh, modifier = Modifier.fillMaxSize()) {
                if (disk == null) {
                    when (val d = vm.disks) {
                        Load.Loading -> LoadingBox()
                        is Load.Failed -> ErrorBox(d.error.message ?: "Gagal memuat", onRetry = vm::refresh)
                        is Load.Ready -> if (d.data.isEmpty()) {
                            EmptyBox(Icons.Filled.UsbOff, "Tidak ada HDD/SSD yang tercolok ke server.\nColokkan disk lalu tarik ke bawah untuk memuat ulang.")
                        } else {
                            LazyColumn(Modifier.fillMaxSize()) {
                                items(d.data, key = { it.id }) { item ->
                                    ListItem(
                                        headlineContent = { Text(item.label) },
                                        supportingContent = {
                                            val total = item.totalBytes
                                            val free = item.freeBytes
                                            Text(
                                                listOfNotNull(
                                                    item.filesystem?.uppercase(),
                                                    if (total != null && free != null) "${formatBytes(total - free)} terpakai dari ${formatBytes(total)}" else null,
                                                    if (item.readOnly) "hanya baca" else null,
                                                ).joinToString(" · "),
                                            )
                                        },
                                        leadingContent = { Icon(Icons.Filled.Usb, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(36.dp)) },
                                        trailingContent = {
                                            Row {
                                                IconButton(enabled = vm.busy == null, onClick = { manage = item.id to item.label }) {
                                                    Icon(Icons.Filled.Settings, "Atur disk")
                                                }
                                                IconButton(enabled = vm.busy == null, onClick = { ejectAsk = item.id to item.label }) {
                                                    Icon(Icons.Filled.Eject, "Lepas dengan aman")
                                                }
                                            }
                                        },
                                        modifier = Modifier.combinedClickable(onClick = { onOpenDisk(item.id, item.label) }),
                                    )
                                }
                            }
                        }
                    }
                } else {
                    when (val e = vm.entries) {
                        Load.Loading -> LoadingBox()
                        is Load.Failed -> ErrorBox(e.error.message ?: "Gagal memuat", onRetry = vm::refresh)
                        is Load.Ready -> if (e.data.isEmpty()) {
                            EmptyBox(Icons.Filled.Folder, "Folder ini kosong.\nKetuk ikon unggah di atas untuk menambah file.")
                        } else {
                            if (visible.isEmpty()) {
                                EmptyBox(Icons.Filled.Search, "Tidak ada yang cocok dengan \"$query\"")
                            } else id.serverpenyimpanan.android.ui.common.BrowserList(
                                visible.map { item ->
                                    id.serverpenyimpanan.android.ui.common.BrowserItem(
                                        key = item.path,
                                        name = item.name,
                                        subtitle = if (item.isDir) null else formatBytes(item.sizeBytes ?: 0),
                                        selected = if (vm.selectMode) item.path in vm.selected else null,
                                        onClick = {
                                            if (vm.selectMode) vm.toggle(item.path) else when {
                                                item.isDir -> onOpenFolder(disk, item.path, item.name)
                                                item.isImage -> onOpenPhoto(client.externalFileUrl(disk, item.path), item.name)
                                                item.isVideo -> onOpenVideo(client.externalFileUrl(disk, item.path), item.name)
                                                else -> menuFor = item
                                            }
                                        },
                                        onLongClick = { if (vm.selectMode) vm.toggle(item.path) else vm.startSelect(item.path) },
                                        preview = {
                                            Icon(iconFor(item), null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(28.dp))
                                            if (!item.isDir && (item.isImage || item.mediaType == "video")) {
                                                AsyncImage(
                                                    model = client.externalThumbnailUrl(disk, item.path),
                                                    contentDescription = null,
                                                    contentScale = ContentScale.Crop,
                                                    modifier = Modifier.fillMaxSize(),
                                                )
                                            }
                                        },
                                        menu = {
                                            Box {
                                                IconButton(onClick = { menuFor = item }) { Icon(Icons.Filled.MoreVert, "Menu") }
                                                DropdownMenu(expanded = menuFor == item, onDismissRequest = { menuFor = null }) {
                                                    if (!item.isDir) {
                                                        DropdownMenuItem(
                                                            text = { Text("Salin ke server") },
                                                            leadingIcon = { Icon(Icons.Filled.CloudUpload, null) },
                                                            enabled = vm.busy == null,
                                                            onClick = { menuFor = null; importAsk = item },
                                                        )
                                                    }
                                                    DropdownMenuItem(
                                                        text = { Text("Ganti nama") },
                                                        leadingIcon = { Icon(Icons.Filled.DriveFileRenameOutline, null) },
                                                        enabled = writable,
                                                        onClick = { menuFor = null; renameFor = item },
                                                    )
                                                    DropdownMenuItem(
                                                        text = { Text("Hapus") },
                                                        leadingIcon = { Icon(Icons.Filled.Delete, null) },
                                                        enabled = writable,
                                                        onClick = { menuFor = null; deleteFor = item },
                                                    )
                                                }
                                            }
                                        },
                                    )
                                },
                                layout,
                            )
                        }
                    }
                }
            }
            vm.busy?.let { label ->
                Column(Modifier.fillMaxWidth().align(Alignment.TopCenter).background(MaterialTheme.colorScheme.surfaceVariant)) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    Text(label, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
                }
            }
        }
        }
    }

    importAsk?.let { item ->
        AlertDialog(
            onDismissRequest = { importAsk = null },
            title = { Text(item.name) },
            text = {
                Text("Salin file ini (${formatBytes(item.sizeBytes ?: 0)}) ke penyimpanan server? File asli di disk tidak diubah.")
            },
            confirmButton = {
                TextButton(onClick = { importAsk = null; vm.importToServer(item, toast) }) { Text("Salin ke server") }
            },
            dismissButton = { TextButton(onClick = { importAsk = null }) { Text("Batal") } },
        )
    }
    if (newFolder) {
        NameDialog("Folder baru", "", "Buat", onDismiss = { newFolder = false }) { name ->
            newFolder = false
            vm.createFolder(name, toast)
        }
    }
    renameFor?.let { item ->
        NameDialog("Ganti nama", item.name, "Simpan", onDismiss = { renameFor = null }) { name ->
            renameFor = null
            vm.rename(item, name, toast)
        }
    }
    deleteFor?.let { item ->
        AlertDialog(
            onDismissRequest = { deleteFor = null },
            title = { Text("Hapus permanen?") },
            text = {
                Text(
                    if (item.isDir) "Folder \"${item.name}\" beserta seluruh isinya akan dihapus dari disk. Tidak masuk sampah dan tidak bisa dikembalikan."
                    else "\"${item.name}\" akan dihapus dari disk. Tidak masuk sampah dan tidak bisa dikembalikan.",
                )
            },
            confirmButton = {
                TextButton(onClick = { deleteFor = null; vm.delete(item, toast) }) {
                    Text("Hapus", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { deleteFor = null }) { Text("Batal") } },
        )
    }
    if (bulkDelete) {
        AlertDialog(
            onDismissRequest = { bulkDelete = false },
            title = { Text("Hapus ${vm.selected.size} item dari disk?") },
            text = { Text("Dihapus PERMANEN dari disk (tidak masuk trash), termasuk isi folder.") },
            confirmButton = {
                TextButton(onClick = { bulkDelete = false; vm.deleteSelected(toast) }) {
                    Text("Hapus", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { bulkDelete = false }) { Text("Batal") } },
        )
    }
    if (bulkMove) {
        AlertDialog(
            onDismissRequest = { bulkMove = false },
            title = { Text("Pindahkan ${vm.selected.size} item") },
            text = {
                Column {
                    ListItem(
                        headlineContent = { Text("Ke folder lain di disk ini") },
                        leadingContent = { Icon(Icons.Filled.Folder, null) },
                        modifier = Modifier.clickable(enabled = writable) { bulkMove = false; pickFolder = true },
                    )
                    ListItem(
                        headlineContent = { Text("Ke server") },
                        supportingContent = { Text("File disalin ke server lalu dihapus dari disk. Folder dilewati.") },
                        leadingContent = { Icon(Icons.Filled.CloudUpload, null) },
                        modifier = Modifier.clickable(enabled = writable) { bulkMove = false; vm.importSelected(true, toast) },
                    )
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { bulkMove = false }) { Text("Batal") } },
        )
    }
    if (pickFolder && disk != null) {
        DiskFolderPicker(disk, exclude = vm.selected, onDismiss = { pickFolder = false }) { target ->
            pickFolder = false
            vm.moveSelected(target, toast)
        }
    }
    manage?.let { (id, label) ->
        DiskSettingsDialog(
            diskId = id,
            label = label,
            onDismiss = { manage = null },
            onChanged = { if (disk == null) vm.refresh() else onEjected() },
        )
    }
    ejectAsk?.let { (id, label) ->
        AlertDialog(
            onDismissRequest = { ejectAsk = null },
            icon = { Icon(Icons.Filled.Eject, null) },
            title = { Text("Lepas dengan aman?") },
            text = { Text("Semua data akan ditulis ke \"$label\" lalu disk dilepas. Cabut kabel disk setelah muncul pesan aman dicabut.") },
            confirmButton = {
                TextButton(onClick = {
                    ejectAsk = null
                    vm.eject(id, label) { ok, msg ->
                        toast(msg)
                        if (ok && disk != null) onEjected()
                    }
                }) { Text("Lepas") }
            },
            dismissButton = { TextButton(onClick = { ejectAsk = null }) { Text("Batal") } },
        )
    }
}

/** Penampil foto sederhana dari URL (dipakai untuk file di disk eksternal). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UrlPhotoScreen(url: String, title: String, onBack: () -> Unit) {
    Scaffold(
        containerColor = Color.Black,
        topBar = {
            TopAppBar(
                title = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Kembali") } },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color.Black,
                    titleContentColor = Color.White,
                    navigationIconContentColor = Color.White,
                ),
            )
        },
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
            AsyncImage(model = url, contentDescription = title, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
        }
    }
}


/** Pilih folder tujuan di disk yang sama (hanya folder; folder bertanda tidak bisa dimasuki). */
@Composable
private fun DiskFolderPicker(disk: String, exclude: Set<String>, onDismiss: () -> Unit, onPick: (String) -> Unit) {
    val api = LocalContext.current.container.client().api
    var current by remember { mutableStateOf("") }
    var folders by remember { mutableStateOf<List<ExternalEntry>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    androidx.compose.runtime.LaunchedEffect(current) {
        folders = null
        try {
            folders = apiCall { api.externalEntries(disk, current) }.items.filter { it.isDir && it.path !in exclude }
            error = null
        } catch (e: ApiException) {
            error = e.message
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (current.isBlank()) "Akar disk" else "/$current", maxLines = 1, overflow = TextOverflow.Ellipsis) },
        text = {
            Column(Modifier.heightIn(max = 420.dp)) {
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                LazyColumn {
                    if (current.isNotBlank()) {
                        item {
                            ListItem(
                                headlineContent = { Text("..  (naik satu folder)") },
                                leadingContent = { Icon(Icons.Filled.Folder, null) },
                                modifier = Modifier.clickable { current = current.substringBeforeLast("/", "") },
                            )
                        }
                    }
                    val list = folders
                    if (list == null && error == null) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
                    items(list.orEmpty(), key = { it.path }) { f ->
                        ListItem(
                            headlineContent = { Text(f.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            leadingContent = { Icon(Icons.Filled.Folder, null, tint = MaterialTheme.colorScheme.primary) },
                            modifier = Modifier.clickable { current = f.path },
                        )
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onPick(current) }) { Text("Pindahkan ke sini") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Batal") } },
    )
}
