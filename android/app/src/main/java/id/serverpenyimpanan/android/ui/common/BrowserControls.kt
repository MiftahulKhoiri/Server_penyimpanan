package id.serverpenyimpanan.android.ui.common

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.automirrored.filled.ViewList
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.ViewAgenda
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import id.serverpenyimpanan.android.data.settings.FileLayout
import id.serverpenyimpanan.android.ui.files.SelectMark
import id.serverpenyimpanan.android.ui.files.SortOption

/*
 * Kontrol penjelajah yang sama untuk semua sumber (Server, HP, Disk USB):
 * urutan, tampilan Daftar/Ringkas/Grid, kolom cari, dan daftar item dengan mode tandai.
 */

internal fun FileLayout.next(): FileLayout = FileLayout.entries[(ordinal + 1) % FileLayout.entries.size]

/** Tombol urutkan + menu pilihan (pilihan sama dengan layar Berkas). */
@Composable
fun SortButton(current: SortOption, onSort: (SortOption) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) { Icon(Icons.AutoMirrored.Filled.Sort, "Urutkan") }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            SortOption.entries.forEach { opt ->
                DropdownMenuItem(
                    text = { Text(if (opt == current) "✓ ${opt.label}" else opt.label) },
                    onClick = { open = false; onSort(opt) },
                )
            }
        }
    }
}

/** Ganti tampilan Daftar → Ringkas → Grid. */
@Composable
fun LayoutButton(layout: FileLayout, onChange: (FileLayout) -> Unit) {
    IconButton(onClick = { onChange(layout.next()) }) {
        Icon(
            when (layout) {
                FileLayout.DAFTAR -> Icons.Filled.ViewAgenda
                FileLayout.RINGKAS -> Icons.Filled.GridView
                FileLayout.GRID -> Icons.AutoMirrored.Filled.ViewList
            },
            "Ganti tampilan (sekarang: ${layout.title})",
        )
    }
}

/** Kolom cari di judul TopAppBar. */
@Composable
fun SearchField(text: String, onChange: (String) -> Unit, placeholder: String = "Cari nama file", onSearch: () -> Unit = {}) {
    TextField(
        value = text,
        onValueChange = onChange,
        placeholder = { Text(placeholder) },
        singleLine = true,
        colors = TextFieldDefaults.colors(
            focusedContainerColor = Color.Transparent,
            unfocusedContainerColor = Color.Transparent,
        ),
        keyboardActions = KeyboardActions(onSearch = { onSearch() }),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        modifier = Modifier.fillMaxWidth(),
    )
}

/** Urutkan daftar lokal (HP / Disk USB) seperti urutan server; folder selalu di atas. */
fun <T> sortLocal(
    items: List<T>,
    sort: SortOption,
    isDir: (T) -> Boolean,
    name: (T) -> String,
    size: (T) -> Long,
    modified: (T) -> Long,
): List<T> {
    val byField: Comparator<T> = when (sort.field) {
        "size" -> compareBy(size)
        "name" -> compareBy { name(it).lowercase() }
        else -> compareBy(modified)
    }
    val ordered = if (sort.order == "desc") byField.reversed() else byField
    return items.sortedWith(compareBy<T> { !isDir(it) }.then(ordered))
}

/** Satu baris/kotak di penjelajah. [selected] null = tidak sedang mode tandai. */
class BrowserItem(
    val key: String,
    val name: String,
    val subtitle: String?,
    val selected: Boolean?,
    val onClick: () -> Unit,
    val onLongClick: () -> Unit,
    val preview: @Composable BoxScope.() -> Unit,
    val menu: (@Composable () -> Unit)? = null,
    val extra: (@Composable () -> Unit)? = null,
)

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun BrowserList(items: List<BrowserItem>, layout: FileLayout, modifier: Modifier = Modifier) {
    when (layout) {
        FileLayout.GRID -> LazyVerticalGrid(GridCells.Adaptive(108.dp), modifier.fillMaxSize()) {
            items(items, key = { it.key }) { item ->
                Column(
                    Modifier.padding(4.dp).combinedClickable(onClick = item.onClick, onLongClick = item.onLongClick),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(
                        Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(8.dp)),
                        contentAlignment = Alignment.Center,
                    ) {
                        item.preview(this)
                        item.selected?.let { SelectMark(it, Modifier.align(Alignment.TopEnd)) }
                        if (item.selected == null) item.menu?.let { m -> Box(Modifier.align(Alignment.BottomEnd)) { m() } }
                    }
                    Text(
                        item.name, style = MaterialTheme.typography.labelMedium, maxLines = 2,
                        overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
        }
        else -> LazyColumn(modifier.fillMaxSize()) {
            items(items, key = { it.key }) { item ->
                val compact = layout == FileLayout.RINGKAS
                ListItem(
                    headlineContent = { Text(item.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    supportingContent = if (compact || (item.subtitle == null && item.extra == null)) null else {
                        {
                            Column {
                                item.subtitle?.let { Text(it) }
                                item.extra?.invoke()
                            }
                        }
                    },
                    leadingContent = {
                        Box(
                            Modifier.size(if (compact) 32.dp else 44.dp).clip(RoundedCornerShape(6.dp)),
                            contentAlignment = Alignment.Center,
                        ) {
                            item.preview(this)
                            item.selected?.let { SelectMark(it, Modifier.align(Alignment.TopEnd)) }
                        }
                    },
                    trailingContent = when {
                        item.selected != null -> null
                        compact && item.subtitle != null -> {
                            {
                                Box {
                                    Text(item.subtitle, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline,
                                        modifier = Modifier.padding(end = if (item.menu != null) 40.dp else 0.dp).align(Alignment.CenterStart))
                                    item.menu?.let { m -> Box(Modifier.align(Alignment.CenterEnd)) { m() } }
                                }
                            }
                        }
                        else -> item.menu
                    },
                    modifier = Modifier.combinedClickable(onClick = item.onClick, onLongClick = item.onLongClick)
                        .then(if (compact) Modifier.padding(vertical = 0.dp) else Modifier),
                )
            }
        }
    }
}
