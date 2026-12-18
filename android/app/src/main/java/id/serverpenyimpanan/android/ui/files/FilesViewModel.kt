package id.serverpenyimpanan.android.ui.files

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import id.serverpenyimpanan.android.AppContainer
import id.serverpenyimpanan.android.data.api.ApiException
import id.serverpenyimpanan.android.data.api.CategoryOut
import id.serverpenyimpanan.android.data.api.CopyFileRequest
import id.serverpenyimpanan.android.data.api.FavoriteRequest
import id.serverpenyimpanan.android.data.api.FileOut
import id.serverpenyimpanan.android.data.api.FolderCreate
import id.serverpenyimpanan.android.data.api.FolderDetail
import id.serverpenyimpanan.android.data.api.FolderMoveRequest
import id.serverpenyimpanan.android.data.api.FolderOut
import id.serverpenyimpanan.android.data.api.MoveFileRequest
import id.serverpenyimpanan.android.data.api.RenameRequest
import id.serverpenyimpanan.android.data.api.apiCall
import id.serverpenyimpanan.android.data.upload.UriChunkSource
import id.serverpenyimpanan.android.data.api.FileCheckItem
import id.serverpenyimpanan.android.data.local.checkOnServer
import id.serverpenyimpanan.android.data.local.sha256Of
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

enum class SortOption(val label: String, val field: String, val order: String) {
    NAME("Nama (A–Z)", "name", "asc"),
    NAME_DESC("Nama (Z–A)", "name", "desc"),
    NEWEST("Terbaru diunggah", "created_at", "desc"),
    OLDEST("Terlama diunggah", "created_at", "asc"),
    UPDATED("Terakhir diubah", "updated_at", "desc"),
    LARGEST("Terbesar", "size", "desc"),
    SMALLEST("Terkecil", "size", "asc"),
    ;

    companion object {
        fun fromKey(key: String?): SortOption = entries.firstOrNull { it.name == key } ?: NAME
    }
}

data class FilesState(
    val loading: Boolean = true,
    val error: ApiException? = null,
    val detail: FolderDetail? = null,
    val folders: List<FolderOut> = emptyList(),
    val files: List<FileOut> = emptyList(),
    val total: Int = 0,
    val page: Int = 1,
    val loadingMore: Boolean = false,
)

class FilesViewModel(private val app: AppContainer, val folderId: String?, val category: String? = null) : ViewModel() {
    /** Kategori jenis file untuk ditampilkan di atas root Berkas (null = tidak ditampilkan). */
    var categories by mutableStateOf<List<CategoryOut>>(emptyList())
        private set

    var state by mutableStateOf(FilesState())
        private set
    var query by mutableStateOf("")
        private set
    var sort by mutableStateOf(SortOption.fromKey(app.settings.fileSort.value))
        private set
    /** Pesan singkat untuk Snackbar (null setelah ditampilkan). */
    var message by mutableStateOf<String?>(null)

    private val api get() = app.client().api

    init {
        refresh()
    }

    fun refresh() {
        state = state.copy(loading = true, error = null)
        viewModelScope.launch {
            try {
                coroutineScope {
                    val searching = query.isNotBlank()
                    val detail = folderId?.let { async { apiCall { api.getFolder(it) } } }
                    val folders = async {
                        if (searching || category != null) emptyList() else apiCall { api.listFolders(folderId) }
                    }
                    val files = async {
                        apiCall {
                            api.listFiles(
                                folderId = if (searching) null else folderId,
                                query = query.ifBlank { null },
                                sort = sort.field, order = sort.order, page = 1, pageSize = PAGE,
                                category = category,
                            )
                        }
                    }
                    if (folderId == null && category == null) {
                        launch { categories = runCatching { apiCall { api.categories() }.items }.getOrDefault(categories) }
                    }
                    val list = files.await()
                    state = FilesState(
                        loading = false,
                        detail = detail?.await(),
                        folders = sortFolders(folders.await()),
                        files = list.items,
                        total = list.total,
                        page = 1,
                    )
                }
            } catch (e: ApiException) {
                state = state.copy(loading = false, error = e)
            }
        }
    }

    fun loadMore() {
        val s = state
        if (s.loading || s.loadingMore || s.files.size >= s.total) return
        state = s.copy(loadingMore = true)
        viewModelScope.launch {
            try {
                val next = apiCall {
                    api.listFiles(
                        folderId = if (query.isNotBlank()) null else folderId,
                        query = query.ifBlank { null }, sort = sort.field, order = sort.order,
                        page = s.page + 1, pageSize = PAGE, category = category,
                    )
                }
                state = state.copy(files = state.files + next.items, page = s.page + 1, total = next.total, loadingMore = false)
            } catch (e: ApiException) {
                state = state.copy(loadingMore = false)
                message = e.message
            }
        }
    }

    fun search(text: String) {
        query = text
        refresh()
    }

    /** Urutan disimpan di setelan sehingga berlaku di semua folder dan setelah aplikasi dibuka ulang. */
    fun changeSort(option: SortOption) {
        app.settings.setFileSort(option.name)
        applySort(option)
    }

    /** Terapkan urutan (mis. setelah diubah dari Pengaturan) tanpa menyimpan ulang. */
    fun applySort(option: SortOption) {
        if (option == sort) return
        sort = option
        refresh()
    }

    private fun sortFolders(list: List<FolderOut>) = when (sort) {
        SortOption.NEWEST -> list.sortedByDescending { it.createdAt }
        SortOption.OLDEST -> list.sortedBy { it.createdAt }
        SortOption.UPDATED -> list.sortedByDescending { it.updatedAt }
        SortOption.NAME_DESC -> list.sortedByDescending { it.name.lowercase() }
        else -> list.sortedBy { it.name.lowercase() }
    }

    // ---------------- Aksi ----------------
    private fun act(success: String, block: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                block()
                message = success
                refresh()
            } catch (e: ApiException) {
                message = e.message
            }
        }
    }

    fun createFolder(name: String) = act("Folder \"$name\" dibuat") { apiCall { api.createFolder(FolderCreate(name, folderId)) } }

    fun renameFile(file: FileOut, name: String) = act("Nama diganti") { apiCall { api.renameFile(file.id, RenameRequest(name)) } }

    fun renameFolder(folder: FolderOut, name: String) = act("Nama diganti") { apiCall { api.renameFolder(folder.id, RenameRequest(name)) } }

    fun moveFile(file: FileOut, target: String?) = act("Dipindahkan") { apiCall { api.moveFile(file.id, MoveFileRequest(target)) } }

    fun moveFolder(folder: FolderOut, target: String?) = act("Dipindahkan") { apiCall { api.moveFolder(folder.id, FolderMoveRequest(target)) } }

    fun copyFile(file: FileOut, target: String?) = act("Disalin") { apiCall { api.copyFile(file.id, CopyFileRequest(folderId = target)) } }

    // ---------------- Tandai banyak file ----------------
    var selected by mutableStateOf<Set<String>>(emptySet())
        private set
    var selectMode by mutableStateOf(false)
        private set

    fun startSelect(fileId: String? = null) {
        selectMode = true
        selected = fileId?.let { setOf(it) } ?: emptySet()
    }

    fun toggle(fileId: String) {
        selected = if (fileId in selected) selected - fileId else selected + fileId
    }

    fun selectAll() {
        selected = state.files.map { it.id }.toSet()
    }

    fun clearSelection() {
        selectMode = false
        selected = emptySet()
    }

    private fun bulk(verb: String, action: suspend (String) -> Unit) {
        val ids = selected.toList()
        clearSelection()
        viewModelScope.launch {
            var ok = 0
            var lastError: String? = null
            for (id in ids) {
                try {
                    action(id)
                    ok++
                } catch (e: ApiException) {
                    lastError = e.message
                }
            }
            message = if (lastError == null) "$ok file $verb" else "$ok dari ${ids.size} file $verb. $lastError"
            refresh()
        }
    }

    fun deleteSelected() = bulk("dipindahkan ke trash") { apiCall { api.deleteFile(it) } }

    fun moveSelected(target: String?) = bulk("dipindahkan") { apiCall { api.moveFile(it, MoveFileRequest(target)) } }

    fun deleteFile(file: FileOut) = act("\"${file.name}\" dipindahkan ke trash") { apiCall { api.deleteFile(file.id) } }

    fun deleteFolder(folder: FolderOut) = act("Folder \"${folder.name}\" dipindahkan ke trash") { apiCall { api.deleteFolder(folder.id) } }

    fun toggleFavorite(file: FileOut) = act(
        if (file.isFavorite) "\"${file.name}\" dihapus dari Favorit" else "\"${file.name}\" ditambahkan ke Favorit",
    ) { apiCall { api.setFavorite(file.id, FavoriteRequest(!file.isFavorite)) } }

    fun download(file: FileOut) {
        app.transfers.enqueueDownload(file)
        message = "Mengunduh \"${file.name}\" ke folder Download/Penyimpanan"
    }

    /** Upload file pilihan pengguna ke folder ini (berjalan di latar belakang). */
    data class PendingUpload(val uri: Uri, val name: String, val size: Long?)

    /** File yang isinya sudah ada di server; menunggu pilihan "Lewati" / "Tetap unggah". */
    var duplicates by mutableStateOf<List<PendingUpload>>(emptyList())
        private set
    var checking by mutableStateOf(false)
        private set

    fun upload(uris: List<Uri>, context: Context) {
        val resolver = context.contentResolver
        val items = uris.map { uri ->
            // Izin baca permanen agar upload tetap bisa berjalan/dilanjutkan setelah aplikasi ditutup.
            runCatching { resolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            PendingUpload(uri, UriChunkSource.queryName(context, uri), UriChunkSource.querySize(resolver, uri))
        }
        checking = true
        message = "Memeriksa apakah file sudah ada di server…"
        viewModelScope.launch {
            // Cek isi (SHA-256 + ukuran) supaya file yang sama tidak tersimpan dua kali.
            val dup = try {
                val known = items.filter { it.size != null }
                val checks = known.map { FileCheckItem(it.name, it.size!!, sha256Of(resolver, it.uri)) }
                val results = checkOnServer(app.client().api, checks)
                known.filterIndexed { i, _ -> results.getOrNull(i)?.verified == true }
            } catch (e: ApiException) {
                emptyList()
            }
            checking = false
            val fresh = items - dup.toSet()
            enqueue(fresh)
            duplicates = dup
            if (dup.isNotEmpty() && fresh.isEmpty()) message = null
        }
    }

    private fun enqueue(items: List<PendingUpload>) {
        if (items.isEmpty()) return
        items.forEach { app.transfers.enqueueUpload(it.uri, it.name, folderId, it.size) }
        message = (if (items.size == 1) "Upload dimulai" else "${items.size} file masuk antrean upload") +
            " · jeda/batal lewat tab Transfer atau notifikasi"
    }

    fun resolveDuplicates(uploadAnyway: Boolean) {
        val dup = duplicates
        duplicates = emptyList()
        if (uploadAnyway) enqueue(dup) else message = "${dup.size} file dilewati karena sudah ada di server"
    }

    companion object {
        private const val PAGE = 100
    }
}
