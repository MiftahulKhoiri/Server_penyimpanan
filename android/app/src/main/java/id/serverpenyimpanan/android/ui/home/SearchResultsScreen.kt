package id.serverpenyimpanan.android.ui.home

import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.SearchOff
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import id.serverpenyimpanan.android.AppContainer
import id.serverpenyimpanan.android.data.api.ApiException
import id.serverpenyimpanan.android.data.api.FileOut
import id.serverpenyimpanan.android.data.api.apiCall
import id.serverpenyimpanan.android.ui.account.SubScaffold
import id.serverpenyimpanan.android.ui.common.EmptyBox
import id.serverpenyimpanan.android.ui.common.ErrorBox
import id.serverpenyimpanan.android.ui.common.Load
import id.serverpenyimpanan.android.ui.common.LoadingBox
import id.serverpenyimpanan.android.ui.common.appViewModel
import id.serverpenyimpanan.android.ui.common.formatBytes
import kotlinx.coroutines.launch

class SearchResultsViewModel(private val app: AppContainer, val query: String) : ViewModel() {
    var result by mutableStateOf<Load<List<FileOut>>>(Load.Loading)
        private set

    init {
        viewModelScope.launch {
            result = try {
                Load.Ready(apiCall { app.client().api.suggestFiles(query, 100) }.items)
            } catch (e: ApiException) {
                Load.Failed(e)
            }
        }
    }
}

/** Hasil cari dari semua folder (termasuk nama yang mirip). */
@Composable
fun SearchResultsScreen(query: String, onOpenFile: (FileOut) -> Unit, onBack: () -> Unit) {
    val vm = appViewModel(key = "search-$query") { SearchResultsViewModel(it, query) }
    SubScaffold("Hasil \"$query\"", onBack) { modifier ->
        when (val r = vm.result) {
            Load.Loading -> LoadingBox(modifier)
            is Load.Failed -> ErrorBox(r.error.message ?: "Gagal mencari", onRetry = null, modifier = modifier)
            is Load.Ready -> if (r.data.isEmpty()) {
                EmptyBox(Icons.Filled.SearchOff, "Tidak ada file yang cocok", modifier)
            } else {
                LazyColumn(modifier) {
                    items(r.data, key = { it.id }) { file ->
                        val style = categoryStyle(file.mediaType)
                        ListItem(
                            headlineContent = { Text(file.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            supportingContent = { Text(formatBytes(file.sizeBytes)) },
                            leadingContent = { Icon(style.icon, null, tint = style.color) },
                            modifier = Modifier.clickable { onOpenFile(file) },
                        )
                    }
                }
            }
        }
    }
}
