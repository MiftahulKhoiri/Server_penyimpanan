package id.serverpenyimpanan.android.ui.media

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.automirrored.filled.ViewList
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.RadioButton
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.text.style.TextOverflow
import id.serverpenyimpanan.android.data.settings.GalleryLayout
import id.serverpenyimpanan.android.data.settings.GallerySort
import id.serverpenyimpanan.android.ui.common.formatBytes
import id.serverpenyimpanan.android.ui.common.formatDateTime
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import id.serverpenyimpanan.android.AppContainer
import id.serverpenyimpanan.android.container
import id.serverpenyimpanan.android.data.api.ApiException
import id.serverpenyimpanan.android.data.api.FileOut
import id.serverpenyimpanan.android.data.api.apiCall
import id.serverpenyimpanan.android.ui.common.EmptyBox
import id.serverpenyimpanan.android.ui.common.ErrorBox
import id.serverpenyimpanan.android.ui.common.FileThumbnail
import id.serverpenyimpanan.android.ui.common.LoadingBox
import id.serverpenyimpanan.android.ui.common.appViewModel
import id.serverpenyimpanan.android.ui.common.formatDate
import kotlinx.coroutines.launch

/**
 * Daftar media (foto/video) dengan paginasi. Juga dipakai penampil foto sebagai sumber
 * daftar geser (pager), sehingga satu instance dibagi per jenis media.
 */
/** Jenis media di tab Galeri. */
enum class MediaKind(val label: String, val key: String) { PHOTO("Foto", "media-photo"), VIDEO("Video", "media-video"), AUDIO("Musik", "media-audio") }

class MediaListViewModel(private val app: AppContainer, val kind: MediaKind) : ViewModel() {
    val video: Boolean get() = kind == MediaKind.VIDEO
    val audio: Boolean get() = kind == MediaKind.AUDIO
    var items by mutableStateOf<List<FileOut>>(emptyList())
        private set
    var total by mutableIntStateOf(0)
        private set
    var loading by mutableStateOf(true)
        private set
    var error by mutableStateOf<ApiException?>(null)
        private set
    private var page = 0
    private var loadingMore = false
    var sort by mutableStateOf(app.settings.gallerySort.value)
        private set

    init { refresh() }

    private suspend fun fetch(p: Int) = app.client().api.let { api ->
        apiCall {
            when (kind) {
                MediaKind.VIDEO -> api.videos(sort = sort.sortField, order = sort.order, page = p, pageSize = PAGE)
                MediaKind.AUDIO -> api.audio(sort = sort.sortField, order = sort.order, page = p, pageSize = PAGE)
                MediaKind.PHOTO -> api.photos(sort = sort.sortField, order = sort.order, page = p, pageSize = PAGE)
            }
        }
    }

    fun refresh() {
        loading = true
        error = null
        viewModelScope.launch {
            try {
                val list = fetch(1)
                items = list.items
                total = list.total
                page = 1
            } catch (e: ApiException) {
                error = e
            }
            loading = false
        }
    }

    fun applySort(next: GallerySort) {
        if (next == sort) return
        sort = next
        items = emptyList()
        refresh()
    }

    fun loadMore() {
        if (loading || loadingMore || items.size >= total) return
        loadingMore = true
        viewModelScope.launch {
            try {
                val list = fetch(page + 1)
                items = items + list.items
                total = list.total
                page += 1
            } catch (_: ApiException) {
            }
            loadingMore = false
        }
    }

    companion object { const val PAGE = 120 }
}

@Composable
fun mediaListViewModel(video: Boolean): MediaListViewModel =
    mediaListViewModel(if (video) MediaKind.VIDEO else MediaKind.PHOTO)

@Composable
fun mediaListViewModel(kind: MediaKind): MediaListViewModel =
    appViewModel(key = kind.key) { MediaListViewModel(it, kind) }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GalleryScreen(onOpenPhoto: (index: Int) -> Unit, onOpenVideo: (FileOut) -> Unit) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val settings = LocalContext.current.container.settings
    val sort by settings.gallerySort.collectAsState()
    val layout by settings.galleryLayout.collectAsState()
    var sortMenu by remember { mutableStateOf(false) }
    var layoutMenu by remember { mutableStateOf(false) }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Galeri") },
                actions = {
                    Box {
                        IconButton(onClick = { sortMenu = true }) { Icon(Icons.AutoMirrored.Filled.Sort, "Urutkan") }
                        DropdownMenu(expanded = sortMenu, onDismissRequest = { sortMenu = false }) {
                            Text(
                                "Urutkan",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                            )
                            GallerySort.entries.forEach { opt ->
                                DropdownMenuItem(
                                    text = { Text(opt.title) },
                                    leadingIcon = { RadioButton(selected = opt == sort, onClick = null) },
                                    onClick = { sortMenu = false; settings.setGallerySort(opt) },
                                )
                            }
                        }
                    }
                    Box {
                        IconButton(onClick = { layoutMenu = true }) {
                            Icon(if (layout == GalleryLayout.DAFTAR) Icons.AutoMirrored.Filled.ViewList else Icons.Filled.GridView, "Tampilan")
                        }
                        DropdownMenu(expanded = layoutMenu, onDismissRequest = { layoutMenu = false }) {
                            Text(
                                "Tampilan",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                            )
                            GalleryLayout.entries.forEach { opt ->
                                DropdownMenuItem(
                                    text = { Text(opt.title) },
                                    leadingIcon = { RadioButton(selected = opt == layout, onClick = null) },
                                    onClick = { layoutMenu = false; settings.setGalleryLayout(opt) },
                                )
                            }
                        }
                    }
                },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            PrimaryTabRow(selectedTabIndex = tab) {
                MediaKind.entries.forEachIndexed { i, kind ->
                    Tab(selected = tab == i, onClick = { tab = i }, text = { Text(kind.label) })
                }
            }
            val vm = mediaListViewModel(MediaKind.entries[tab])
            LaunchedEffect(vm, sort) { vm.applySort(sort) }
            MediaGrid(vm, layout, onClick = { index, file -> if (tab == 0) onOpenPhoto(index) else onOpenVideo(file) })
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MediaGrid(vm: MediaListViewModel, layout: GalleryLayout, onClick: (Int, FileOut) -> Unit) {
    val client = LocalContext.current.container.client()
    val error = vm.error
    when {
        vm.loading && vm.items.isEmpty() -> LoadingBox()
        error != null && vm.items.isEmpty() -> ErrorBox(error.message ?: "Gagal memuat", onRetry = vm::refresh)
        else -> PullToRefreshBox(isRefreshing = vm.loading, onRefresh = vm::refresh, modifier = Modifier.fillMaxSize()) {
            if (vm.items.isEmpty()) {
                EmptyBox(
                    if (vm.audio) Icons.Filled.LibraryMusic else Icons.Filled.PhotoLibrary,
                    when (vm.kind) {
                        MediaKind.VIDEO -> "Belum ada video"
                        MediaKind.AUDIO -> "Belum ada musik"
                        MediaKind.PHOTO -> "Belum ada foto"
                    },
                )
            } else {
                val grid = rememberLazyGridState()
                val nearEnd by remember {
                    derivedStateOf {
                        (grid.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0) >= grid.layoutInfo.totalItemsCount - 30
                    }
                }
                LaunchedEffect(nearEnd, vm.items.size) { if (nearEnd) vm.loadMore() }
                // Kelompokkan per tanggal unggah bila urutannya menurut tanggal; selain itu satu kelompok tanpa judul.
                val byDate = vm.sort.byDate
                val groups = remember(vm.items, byDate) {
                    if (byDate) vm.items.withIndex().groupBy { formatDate(it.value.createdAt) } else mapOf("" to vm.items.withIndex().toList())
                }
                // Musik selalu berupa daftar (tidak ada gambar pratinjau).
                val list = layout == GalleryLayout.DAFTAR || vm.audio
                LazyVerticalGrid(
                    columns = if (list) GridCells.Fixed(1) else GridCells.Adaptive(layout.cellDp.dp),
                    state = grid,
                    contentPadding = PaddingValues(2.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    groups.forEach { (date, entries) ->
                        if (date.isNotEmpty()) {
                            item(span = { GridItemSpan(maxLineSpan) }, key = "h-$date") {
                                Text(date, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(8.dp, 12.dp, 8.dp, 4.dp))
                            }
                        }
                        items(entries, key = { it.value.id }) { (index, file) ->
                            if (list) {
                                ListItem(
                                    headlineContent = { Text(file.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                    supportingContent = {
                                        val dur = file.durationSeconds?.let { d -> " · %d:%02d".format(d.toInt() / 60, d.toInt() % 60) }.orEmpty()
                                        Text("${formatBytes(file.sizeBytes)}$dur · ${formatDateTime(file.createdAt)}")
                                    },
                                    leadingContent = {
                                        Box(Modifier.size(56.dp).clip(RoundedCornerShape(6.dp))) {
                                            FileThumbnail(file, client.thumbnailUrl(file.id), Modifier.fillMaxSize(), iconSize = 28)
                                            if (vm.video) {
                                                Icon(
                                                    Icons.Filled.PlayCircle, null, tint = Color.White,
                                                    modifier = Modifier.align(Alignment.Center).size(24.dp),
                                                )
                                            }
                                        }
                                    },
                                    modifier = Modifier.clickable { onClick(index, file) },
                                )
                            } else {
                                Box(
                                    Modifier.padding(2.dp).aspectRatio(1f).clip(RoundedCornerShape(4.dp))
                                        .clickable { onClick(index, file) },
                                ) {
                                    FileThumbnail(file, client.thumbnailUrl(file.id), Modifier.fillMaxSize(), iconSize = 36)
                                    if (vm.video) {
                                        Icon(
                                            Icons.Filled.PlayCircle, null, tint = Color.White,
                                            modifier = Modifier.align(Alignment.Center).fillMaxWidth(0.35f).aspectRatio(1f),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
