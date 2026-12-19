package id.serverpenyimpanan.android.ui.phone

import id.serverpenyimpanan.android.container
import androidx.compose.runtime.collectAsState
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import android.content.ActivityNotFoundException
import android.media.MediaScannerConnection
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.SdCard
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.viewModelScope
import coil3.compose.AsyncImage
import id.serverpenyimpanan.android.AppContainer
import id.serverpenyimpanan.android.data.api.ApiException
import id.serverpenyimpanan.android.data.api.FileCheckItem
import id.serverpenyimpanan.android.data.local.checkOnServer
import id.serverpenyimpanan.android.ui.common.EmptyBox
import id.serverpenyimpanan.android.ui.common.LoadingBox
import id.serverpenyimpanan.android.ui.common.appViewModel
import id.serverpenyimpanan.android.ui.common.formatBytes
import id.serverpenyimpanan.android.ui.common.toast
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private val IMAGE_EXT = setOf("jpg", "jpeg", "png", "webp", "gif", "heic", "heif", "bmp")
private val VIDEO_EXT = setOf("mp4", "mkv", "mov", "3gp", "webm", "avi")
private val AUDIO_EXT = setOf("mp3", "m4a", "aac", "flac", "ogg", "opus", "wav", "amr")

internal fun iconForLocal(f: File): ImageVector = when {
    f.isDirectory -> Icons.Filled.Folder
    f.extension.lowercase() in IMAGE_EXT -> Icons.Filled.Image
    f.extension.lowercase() in VIDEO_EXT -> Icons.Filled.Movie
    f.extension.lowercase() in AUDIO_EXT -> Icons.Filled.Audiotrack
    else -> Icons.AutoMirrored.Filled.InsertDriveFile
}

private fun hasPreview(f: File) = f.isFile && (f.extension.lowercase() in IMAGE_EXT || f.extension.lowercase() in VIDEO_EXT)

class PhoneFilesViewModel(private val app: AppContainer, val path: String) : ViewModel() {
    var entries by mutableStateOf<List<File>?>(null)
        private set
    /** Path absolut file yang sudah ada di server (nama + ukuran sama). */
    var onServer by mutableStateOf<Set<String>>(emptySet())
        private set

    fun load() {
        viewModelScope.launch {
            val list = withContext(Dispatchers.IO) {
                PhoneStorage.resolve(path).listFiles()
                    ?.filter { !it.name.startsWith(".") }
                    ?.sortedWith(compareBy<File>({ !it.isDirectory }, { it.name.lowercase() }))
                    .orEmpty()
            }
            entries = list
            val files = list.filter { it.isFile }
            if (files.isEmpty()) return@launch
            onServer = try {
                val results = checkOnServer(app.client().api, files.map { FileCheckItem(it.name, it.length()) })
                files.filterIndexed { i, _ -> results.getOrNull(i)?.exists == true }.map { it.path }.toSet()
            } catch (e: ApiException) {
                emptySet()
            }
        }
    }

    var selected by mutableStateOf<Set<String>>(emptySet())
        private set
    var selectMode by mutableStateOf(false)
        private set
    fun startSelect(p: String) { selectMode = true; selected = setOf(p) }
    fun toggle(p: String) { selected = if (p in selected) selected - p else selected + p }
    fun clearSelection() { selectMode = false; selected = emptySet() }
    fun selectAll(visible: List<File>) { selected = visible.map { it.path }.toSet() }
    fun selectedFiles(): List<File> = entries.orEmpty().filter { it.path in selected }

    fun deleteSelected(context: android.content.Context, onDone: (String) -> Unit) {
        val files = selectedFiles()
        clearSelection()
        viewModelScope.launch {
            val ok = withContext(Dispatchers.IO) { files.count { if (it.isDirectory) it.deleteRecursively() else it.delete() } }
            MediaScannerConnection.scanFile(context.applicationContext, files.map { it.path }.toTypedArray(), null, null)
            onDone("$ok dari ${files.size} item dihapus dari HP")
            load()
        }
    }

    fun upload(files: List<File>): Int {
        files.filter { it.isFile }.forEach { f ->
            app.transfers.enqueueUpload(Uri.fromFile(f), f.name, null, f.length(), skipIfDuplicate = true)
        }
        return files.count { it.isFile }
    }

    fun delete(context: android.content.Context, file: File, onDone: (String) -> Unit) {
        viewModelScope.launch {
            val ok = withContext(Dispatchers.IO) { if (file.isDirectory) file.deleteRecursively() else file.delete() }
            if (ok) MediaScannerConnection.scanFile(context.applicationContext, arrayOf(file.path), null, null)
            onDone(if (ok) "\"${file.name}\" dihapus dari HP" else "Gagal menghapus \"${file.name}\"")
            load()
        }
    }
}

/** Satu bagian alamat; [onClick] null = bagian aktif (tidak bisa diketuk). */
data class Crumb(val name: String, val onClick: (() -> Unit)?)

/**
 * Label sumber + alamat folder yang selalu tampil di atas daftar (HP / Server / Disk USB).
 * Tiap bagian alamat bisa diketuk untuk langsung lompat ke folder itu; bisa digeser kalau panjang.
 */
@Composable
fun SourceBadge(icon: ImageVector, label: String, color: Color, crumbs: List<Crumb>, onRoot: (() -> Unit)? = null) {
    val scroll = androidx.compose.foundation.rememberScrollState()
    LaunchedEffect(crumbs.size) { scroll.scrollTo(scroll.maxValue) }
    Row(
        Modifier.fillMaxWidth().background(color.copy(alpha = 0.10f)).horizontalScroll(scroll)
            .padding(horizontal = 12.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = color, modifier = Modifier.size(18.dp))
        val rootClickable = onRoot != null && crumbs.isNotEmpty()
        Text(
            label,
            style = MaterialTheme.typography.labelMedium,
            color = color,
            fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
            modifier = Modifier.clip(androidx.compose.foundation.shape.RoundedCornerShape(6.dp))
                .then(if (rootClickable) Modifier.clickable { onRoot?.invoke() } else Modifier)
                .padding(horizontal = 6.dp, vertical = 6.dp),
        )
        crumbs.forEach { c ->
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = color.copy(alpha = 0.6f), modifier = Modifier.size(16.dp))
            Text(
                c.name,
                style = MaterialTheme.typography.labelMedium,
                color = color,
                fontWeight = if (c.onClick == null) androidx.compose.ui.text.font.FontWeight.Bold else null,
                maxLines = 1,
                modifier = Modifier.clip(androidx.compose.foundation.shape.RoundedCornerShape(6.dp))
                    .then(if (c.onClick != null) Modifier.clickable { c.onClick.invoke() } else Modifier)
                    .padding(horizontal = 6.dp, vertical = 6.dp),
            )
        }
    }
}

/** Ubah path "a/b/c" jadi bagian alamat; bagian terakhir aktif. [open] menerima path tujuan. */
fun pathCrumbs(path: String, open: (String) -> Unit, rename: (Int, String) -> String = { _, n -> n }): List<Crumb> {
    val parts = path.split("/").filter { it.isNotBlank() }
    return parts.mapIndexed { i, name ->
        val target = parts.take(i + 1).joinToString("/")
        Crumb(rename(i, name), if (i == parts.lastIndex) null else ({ open(target) }))
    }
}

val PhoneColor = Color(0xFF43A047)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun PhoneFilesScreen(
    path: String,
    onOpenFolder: (String) -> Unit,
    onOpenCleanup: () -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    var access by remember { mutableStateOf(PhoneStorage.hasAccess(context)) }
    val legacy = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        access = PhoneStorage.hasAccess(context)
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { access = PhoneStorage.hasAccess(context) }
    val vm = appViewModel(key = "phone-$path") { PhoneFilesViewModel(it, path) }
    LaunchedEffect(access) { if (access) vm.load() }
    var menuFor by remember { mutableStateOf<File?>(null) }
    var deleteFor by remember { mutableStateOf<File?>(null) }
    var bulkDelete by remember { mutableStateOf(false) }
    val settings = context.container.settings
    val layout by settings.fileLayout.collectAsState()
    val sortKey by settings.fileSort.collectAsState()
    val sort = id.serverpenyimpanan.android.ui.files.SortOption.fromKey(sortKey)
    var searching by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    androidx.activity.compose.BackHandler(enabled = vm.selectMode || searching) {
        if (vm.selectMode) vm.clearSelection() else { searching = false; query = "" }
    }
    val visible = remember(vm.entries, sort, query) {
        val list = vm.entries.orEmpty().filter { query.isBlank() || it.name.contains(query.trim(), ignoreCase = true) }
        id.serverpenyimpanan.android.ui.common.sortLocal(list, sort, { it.isDirectory }, { it.name }, { if (it.isFile) it.length() else 0L }, { it.lastModified() })
    }
    val title = when {
        path.isBlank() -> "File di HP"
        path.startsWith("@") && !path.contains("/") -> "Kartu SD"
        else -> File(path).name
    }
    val volumes = remember { PhoneStorage.volumes(context) }

    Scaffold(
        topBar = {
            if (vm.selectMode) {
                val n = vm.selected.size
                TopAppBar(
                    title = { Text(if (n == 0) "Ketuk item untuk menandai" else "$n dipilih") },
                    navigationIcon = { IconButton(onClick = vm::clearSelection) { Icon(Icons.Filled.Close, "Batal tandai") } },
                    actions = {
                        IconButton(onClick = { vm.selectAll(visible) }) { Icon(Icons.Filled.SelectAll, "Pilih semua") }
                        IconButton(enabled = n > 0, onClick = {
                            val c = vm.upload(vm.selectedFiles())
                            vm.clearSelection()
                            context.toast("$c file masuk antrean unggah ke server")
                        }) { Icon(Icons.Filled.CloudUpload, "Unggah ke server") }
                        IconButton(enabled = n > 0, onClick = { bulkDelete = true }) { Icon(Icons.Filled.Delete, "Hapus dari HP") }
                    },
                )
            } else TopAppBar(
                title = {
                    if (searching) {
                        id.serverpenyimpanan.android.ui.common.SearchField(query, { query = it }, "Cari di folder ini")
                    } else {
                        Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Kembali") } },
                actions = {
                    if (access) {
                        if (searching) {
                            IconButton(onClick = { searching = false; query = "" }) { Icon(Icons.Filled.Close, "Tutup pencarian") }
                        } else {
                            IconButton(onClick = { searching = true }) { Icon(Icons.Filled.Search, "Cari") }
                            IconButton(onClick = {
                                val n = vm.upload(vm.entries.orEmpty().filter { it.path !in vm.onServer })
                                context.toast(if (n == 0) "Semua file di folder ini sudah di server" else "$n file masuk antrean unggah ke server")
                            }) { Icon(Icons.Filled.CloudUpload, "Unggah semua file folder ini ke server") }
                        }
                        id.serverpenyimpanan.android.ui.common.SortButton(sort) { settings.setFileSort(it.name) }
                        id.serverpenyimpanan.android.ui.common.LayoutButton(layout) { settings.setFileLayout(it) }
                        if (!searching) IconButton(onClick = onOpenCleanup) { Icon(Icons.Filled.CleaningServices, "Kosongkan penyimpanan HP") }
                    }
                },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            SourceBadge(
                Icons.Filled.PhoneAndroid, "HP", PhoneColor,
                pathCrumbs(path, onOpenFolder) { i, n -> if (i == 0 && n.startsWith("@")) "Kartu SD" else n },
                onRoot = { onOpenFolder("") },
            )
            // Pilihan lokasi di akar: memori internal / kartu SD (bila ada).
            val atRoot = path.isBlank() || (path.startsWith("@") && !path.contains("/"))
            if (access && atRoot && volumes.size > 1) {
                androidx.compose.foundation.layout.Row(
                    Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    volumes.forEach { v ->
                        val target = if (v.id.isBlank()) "" else "@${v.id}"
                        androidx.compose.material3.FilterChip(
                            selected = path == target,
                            onClick = { if (path != target) onOpenFolder(target) },
                            label = { Text(v.label, maxLines = 1) },
                            leadingIcon = {
                                Icon(if (v.id.isBlank()) Icons.Filled.PhoneAndroid else Icons.Filled.SdCard, null, Modifier.size(18.dp))
                            },
                        )
                    }
                }
            }
            if (!access) {
                Column(
                    Modifier.fillMaxSize().padding(24.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Icon(Icons.Filled.Lock, null, modifier = Modifier.size(56.dp), tint = MaterialTheme.colorScheme.primary)
                    Text(
                        "Untuk melihat dan mengunggah semua file di HP, izinkan \"Akses semua file\" untuk aplikasi ini.",
                        modifier = Modifier.padding(vertical = 16.dp),
                    )
                    Button(onClick = {
                        if (android.os.Build.VERSION.SDK_INT >= 30) {
                            try {
                                context.startActivity(PhoneStorage.accessSettingsIntent(context))
                            } catch (_: ActivityNotFoundException) {
                                context.startActivity(android.content.Intent(android.provider.Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
                            }
                        } else {
                            legacy.launch(PhoneStorage.legacyPermissions)
                        }
                    }) { Text("Beri izin") }
                }
                return@Column
            }
            when (val list = vm.entries) {
                null -> LoadingBox()
                else -> if (list.isEmpty()) {
                    EmptyBox(Icons.Filled.FolderOpen, "Folder ini kosong")
                } else if (visible.isEmpty()) {
                    EmptyBox(Icons.Filled.Search, "Tidak ada yang cocok dengan \"$query\"")
                } else {
                    id.serverpenyimpanan.android.ui.common.BrowserList(
                        visible.map { f ->
                            val synced = f.path in vm.onServer
                            id.serverpenyimpanan.android.ui.common.BrowserItem(
                                key = f.path,
                                name = f.name,
                                subtitle = if (f.isFile) formatBytes(f.length()) else null,
                                selected = if (vm.selectMode) f.path in vm.selected else null,
                                onClick = {
                                    when {
                                        vm.selectMode -> vm.toggle(f.path)
                                        f.isDirectory -> onOpenFolder(PhoneStorage.relative(f))
                                        else -> try {
                                            context.startActivity(PhoneStorage.openIntent(context, f))
                                        } catch (_: Exception) {
                                            context.toast("Tidak ada aplikasi untuk membuka file ini")
                                        }
                                    }
                                },
                                onLongClick = { if (vm.selectMode) vm.toggle(f.path) else vm.startSelect(f.path) },
                                preview = {
                                    Icon(iconForLocal(f), null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(28.dp))
                                    if (hasPreview(f)) {
                                        AsyncImage(model = f, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                                    }
                                },
                                extra = if (synced) { {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(Icons.Filled.CloudDone, null, tint = PhoneColor, modifier = Modifier.size(16.dp))
                                        Text(" sudah di server", color = PhoneColor, style = MaterialTheme.typography.labelSmall)
                                    }
                                } } else null,
                                menu = {
                                    Box {
                                        IconButton(onClick = { menuFor = f }) { Icon(Icons.Filled.MoreVert, "Menu") }
                                        DropdownMenu(expanded = menuFor == f, onDismissRequest = { menuFor = null }) {
                                            if (f.isFile) {
                                                DropdownMenuItem(
                                                    text = { Text(if (synced) "Unggah lagi ke server" else "Unggah ke server") },
                                                    leadingIcon = { Icon(Icons.Filled.CloudUpload, null) },
                                                    onClick = {
                                                        menuFor = null
                                                        vm.upload(listOf(f))
                                                        context.toast("\"${f.name}\" masuk antrean unggah")
                                                    },
                                                )
                                            }
                                            DropdownMenuItem(
                                                text = { Text("Hapus dari HP") },
                                                leadingIcon = { Icon(Icons.Filled.Delete, null) },
                                                onClick = { menuFor = null; deleteFor = f },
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

    if (bulkDelete) {
        val n = vm.selected.size
        val notOnServer = vm.selectedFiles().count { it.isDirectory || it.path !in vm.onServer }
        AlertDialog(
            onDismissRequest = { bulkDelete = false },
            title = { Text("Hapus $n item dari HP?") },
            text = {
                Text(
                    "Dihapus permanen dari HP." +
                        if (notOnServer > 0) " $notOnServer item BELUM dipastikan ada di server." else " Semua salinannya sudah ada di server.",
                )
            },
            confirmButton = {
                TextButton(onClick = { bulkDelete = false; vm.deleteSelected(context) { context.toast(it) } }) {
                    Text("Hapus", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { bulkDelete = false }) { Text("Batal") } },
        )
    }
    deleteFor?.let { f ->
        AlertDialog(
            onDismissRequest = { deleteFor = null },
            title = { Text("Hapus dari HP?") },
            text = {
                Text(
                    (if (f.isDirectory) "Folder \"${f.name}\" beserta isinya" else "\"${f.name}\"") +
                        " akan dihapus permanen dari HP." +
                        if (f.path in vm.onServer) " Salinannya tetap ada di server." else " File ini BELUM ada di server.",
                )
            },
            confirmButton = {
                TextButton(onClick = { deleteFor = null; vm.delete(context, f) { context.toast(it) } }) {
                    Text("Hapus", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { deleteFor = null }) { Text("Batal") } },
        )
    }
}
