package id.serverpenyimpanan.android.ui.external

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Usb
import androidx.compose.material.icons.filled.UsbOff
import androidx.compose.material3.AlertDialog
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
import id.serverpenyimpanan.android.data.api.ExternalImportRequest
import id.serverpenyimpanan.android.data.api.apiCall
import id.serverpenyimpanan.android.ui.common.EmptyBox
import id.serverpenyimpanan.android.ui.common.ErrorBox
import id.serverpenyimpanan.android.ui.common.Load
import id.serverpenyimpanan.android.ui.common.LoadingBox
import id.serverpenyimpanan.android.ui.common.appViewModel
import id.serverpenyimpanan.android.ui.common.formatBytes
import id.serverpenyimpanan.android.ui.common.toast
import kotlinx.coroutines.launch

/** Disk eksternal: daftar disk (disk == null) atau isi satu folder di disk. Hanya baca. */
class ExternalViewModel(private val app: AppContainer, val disk: String?, val path: String) : ViewModel() {
    var disks by mutableStateOf<Load<List<ExternalDisk>>>(Load.Loading)
        private set
    var entries by mutableStateOf<Load<List<ExternalEntry>>>(Load.Loading)
        private set
    var refreshing by mutableStateOf(false)
        private set
    var importing by mutableStateOf<String?>(null)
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
                    Load.Ready(apiCall { api.externalEntries(disk, path) }.items)
                } catch (e: ApiException) {
                    Load.Failed(e)
                }
            }
            refreshing = false
        }
    }

    fun importToServer(entry: ExternalEntry, onDone: (String) -> Unit) {
        val d = disk ?: return
        importing = entry.name
        viewModelScope.launch {
            val msg = try {
                val out = apiCall { app.client().api.importExternal(d, ExternalImportRequest(entry.path)) }
                "Disalin ke server sebagai \"${out.name}\""
            } catch (e: ApiException) {
                e.message ?: "Gagal menyalin"
            }
            importing = null
            onDone(msg)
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
) {
    val vm = appViewModel(key = "external-${disk ?: ""}-$path") { ExternalViewModel(it, disk, path) }
    val context = LocalContext.current
    val client = context.container.client()
    var confirm by remember { mutableStateOf<ExternalEntry?>(null) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(title ?: "Disk eksternal", maxLines = 1, overflow = TextOverflow.Ellipsis)
                },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Kembali") } },
            )
        },
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize()) {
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
                            EmptyBox(Icons.Filled.Folder, "Folder ini kosong")
                        } else {
                            LazyColumn(Modifier.fillMaxSize()) {
                                items(e.data, key = { it.path }) { item ->
                                    ListItem(
                                        headlineContent = { Text(item.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                        supportingContent = if (item.isDir) null else { { Text(formatBytes(item.sizeBytes ?: 0)) } },
                                        leadingContent = {
                                            Box(
                                                Modifier.size(44.dp).clip(RoundedCornerShape(6.dp)),
                                                contentAlignment = Alignment.Center,
                                            ) {
                                                Icon(iconFor(item), null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(28.dp))
                                                if (!item.isDir && (item.isImage || item.mediaType == "video")) {
                                                    AsyncImage(
                                                        model = client.externalThumbnailUrl(disk, item.path),
                                                        contentDescription = null,
                                                        contentScale = ContentScale.Crop,
                                                        modifier = Modifier.fillMaxSize(),
                                                    )
                                                }
                                            }
                                        },
                                        modifier = Modifier.combinedClickable(
                                            onClick = {
                                                when {
                                                    item.isDir -> onOpenFolder(disk, item.path, item.name)
                                                    item.isImage -> onOpenPhoto(client.externalFileUrl(disk, item.path), item.name)
                                                    item.isVideo -> onOpenVideo(client.externalFileUrl(disk, item.path), item.name)
                                                    else -> confirm = item
                                                }
                                            },
                                            onLongClick = { if (!item.isDir) confirm = item },
                                        ),
                                    )
                                }
                            }
                        }
                    }
                }
            }
            if (vm.importing != null) {
                LinearProgressIndicator(Modifier.fillMaxWidth().align(Alignment.TopCenter))
            }
        }
    }

    confirm?.let { item ->
        AlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text(item.name) },
            text = {
                Text("Salin file ini (${formatBytes(item.sizeBytes ?: 0)}) ke penyimpanan server? File asli di disk tidak diubah. Setelah disalin, file bisa dibuka dan diunduh dari Berkas.")
            },
            confirmButton = {
                TextButton(onClick = {
                    confirm = null
                    context.toast("Menyalin \"${item.name}\" ke server…")
                    vm.importToServer(item) { context.toast(it) }
                }) { Text("Salin ke server") }
            },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text("Batal") } },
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
