package id.serverpenyimpanan.android.ui

import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import id.serverpenyimpanan.android.container
import id.serverpenyimpanan.android.data.api.FileOut
import id.serverpenyimpanan.android.data.settings.UiStyle
import id.serverpenyimpanan.android.ui.account.AccountScreen
import id.serverpenyimpanan.android.ui.account.ActivityScreen
import id.serverpenyimpanan.android.ui.account.ChangePasswordScreen
import id.serverpenyimpanan.android.ui.account.ProfileScreen
import id.serverpenyimpanan.android.ui.account.SessionsScreen
import id.serverpenyimpanan.android.ui.admin.AdminScreen
import id.serverpenyimpanan.android.ui.common.DeepLinks
import id.serverpenyimpanan.android.ui.common.toast
import id.serverpenyimpanan.android.ui.external.ExternalScreen
import id.serverpenyimpanan.android.ui.external.UrlPhotoScreen
import id.serverpenyimpanan.android.ui.files.FilesScreen
import id.serverpenyimpanan.android.ui.home.HomeScreen
import id.serverpenyimpanan.android.ui.home.SearchResultsScreen
import id.serverpenyimpanan.android.ui.phone.PhoneCleanupScreen
import id.serverpenyimpanan.android.ui.phone.PhoneFilesScreen
import id.serverpenyimpanan.android.ui.login.LoginScreen
import id.serverpenyimpanan.android.ui.login.ServerSetupScreen
import id.serverpenyimpanan.android.ui.media.GalleryScreen
import id.serverpenyimpanan.android.ui.media.PhotoViewerScreen
import id.serverpenyimpanan.android.ui.media.VideoPlayerScreen
import id.serverpenyimpanan.android.ui.media.mediaListViewModel
import id.serverpenyimpanan.android.ui.transfers.TransfersScreen
import id.serverpenyimpanan.android.ui.theme.LocalUiStyle
import id.serverpenyimpanan.android.ui.trash.TrashScreen

/** Gerbang utama: setelan server → login → aplikasi. */
@Composable
fun AppRoot() {
    val container = LocalContext.current.container
    val serverUrl by container.settings.serverUrl.collectAsState()
    val session by container.tokens.session.collectAsState()
    var editingServer by rememberSaveable { mutableStateOf(false) }

    when {
        serverUrl == null || editingServer -> ServerSetupScreen(onSaved = { editingServer = false })
        session == null -> LoginScreen(onLoggedIn = {}, onChangeServer = { editingServer = true })
        // key: navigasi & ViewModel di-reset bila pengguna/server berganti.
        else -> key(session?.userId, serverUrl) {
            MainNav(onChangeServer = { editingServer = true })
        }
    }
}

private enum class Tab(val route: String, val label: String, val icon: ImageVector) {
    HOME("home", "Beranda", Icons.Filled.Home),
    FILES("files", "Berkas", Icons.Filled.Folder),
    GALLERY("gallery", "Galeri", Icons.Filled.PhotoLibrary),
    TRANSFERS("transfers", "Transfer", Icons.Filled.SwapVert),
    ACCOUNT("account", "Pengaturan", Icons.Filled.Settings),
}

@Composable
private fun MainNav(onChangeServer: () -> Unit) {
    val nav = rememberNavController()
    val context = LocalContext.current
    val entry by nav.currentBackStackEntryAsState()
    val route = entry?.destination?.route
    val style = LocalUiStyle.current
    // Aplikasi selalu dibuka ke Beranda; gaya "Galeri dulu" menaruh Galeri tepat setelahnya.
    val tabs = remember(style) {
        if (style == UiStyle.GALERI) listOf(Tab.HOME, Tab.GALLERY, Tab.FILES, Tab.TRANSFERS, Tab.ACCOUNT) else Tab.entries.toList()
    }
    val startRoute = Tab.HOME.route
    val showBar = Tab.entries.any { it.route == route }
    // Buka layar dari notifikasi (mis. pembaruan aplikasi).
    val deepLink by DeepLinks.pending.collectAsState()
    LaunchedEffect(deepLink) {
        deepLink?.let { target ->
            DeepLinks.pending.value = null
            nav.navigate(target) { launchSingleTop = true }
        }
    }
    // Daftar foto untuk penampil yang dibuka dari layar Berkas (bukan dari galeri).
    var looseList by remember { mutableStateOf<List<FileOut>>(emptyList()) }

    val openFile: (FileOut) -> Unit = { file ->
        when {
            file.isImage -> {
                looseList = listOf(file)
                nav.navigate("photo/loose/0")
            }
            file.isVideo || file.isAudio -> nav.navigate("video/${file.id}?title=${Uri.encode(file.name)}")
            else -> {
                context.container.transfers.enqueueDownload(file)
                context.toast("Mengunduh \"${file.name}\" ke Download/Penyimpanan")
            }
        }
    }

    // Cek berkala apakah server yang dipakai hidup (titik hijau/merah dan pita "tidak terjangkau").
    val activeUrl by context.container.settings.serverUrl.collectAsState()
    id.serverpenyimpanan.android.ui.common.ServerStatusPoller(listOfNotNull(activeUrl))

    Scaffold(
        bottomBar = {
            if (showBar) androidx.compose.foundation.layout.Column {
                id.serverpenyimpanan.android.ui.common.ServerOfflineBanner()
                val items: @Composable RowScope.() -> Unit = {
                    tabs.forEach { tab ->
                        NavigationBarItem(
                            selected = route == tab.route,
                            onClick = { nav.switchTab(tab.route) },
                            icon = { Icon(tab.icon, null) },
                            label = { Text(tab.label) },
                        )
                    }
                }
                if (style == UiStyle.GELAP) {
                    // Gaya "Gelap modern": menu bawah melayang dengan sudut membulat.
                    Surface(
                        modifier = Modifier
                            .navigationBarsPadding()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        shape = RoundedCornerShape(24.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        shadowElevation = 8.dp,
                    ) {
                        NavigationBar(
                            containerColor = Color.Transparent,
                            tonalElevation = 0.dp,
                            windowInsets = WindowInsets(0, 0, 0, 0),
                            content = items,
                        )
                    }
                } else {
                    NavigationBar(content = items)
                }
            }
        },
    ) { padding ->
        // Layar anak punya Scaffold sendiri; hanya padding bawah (bottom bar) yang diteruskan.
        NavHost(nav, startDestination = startRoute, modifier = Modifier.padding(bottom = padding.calculateBottomPadding())) {
            composable(Tab.HOME.route) {
                HomeScreen(
                    onOpenProfile = { nav.navigate("profile") },
                    onSearchAll = { nav.navigate("search?q=${Uri.encode(it)}") },
                    onOpenPhone = { nav.navigate("phone") },
                    onOpenServerFiles = { nav.switchTab(Tab.FILES.route) },
                    onOpenExternal = { nav.navigate("external") },
                    onOpenCategory = { key, title -> nav.navigate("category/$key?title=${Uri.encode(title)}") },
                    onOpenFile = openFile,
                    onOpenExternalDisk = { d, label -> nav.navigate("external/${Uri.encode(d)}?path=&title=${Uri.encode(label)}") },
                )
            }
            composable("search?q={q}", arguments = listOf(navArgument("q") { defaultValue = "" })) { e ->
                SearchResultsScreen(
                    query = e.arguments?.getString("q").orEmpty(),
                    onOpenFile = openFile,
                    onBack = { nav.popBackStack() },
                )
            }
            composable(
                "category/{key}?title={title}",
                arguments = listOf(navArgument("title") { defaultValue = "" }),
            ) { e ->
                FilesScreen(
                    null,
                    onOpenFolder = { nav.navigate("folder/$it") },
                    onOpenFile = openFile,
                    onBack = { nav.popBackStack() },
                    category = e.arguments?.getString("key"),
                    categoryTitle = e.arguments?.getString("title")?.ifBlank { null },
                )
            }
            composable(Tab.FILES.route) {
                FilesScreen(
                    null, onOpenFolder = { nav.navigate("folder/$it") }, onOpenFile = openFile, onBack = null,
                    onOpenExternal = { nav.navigate("external") },
                    onOpenPhone = { nav.navigate("phone") },
                )
            }
            composable("folder/{id}") { e ->
                FilesScreen(
                    e.arguments?.getString("id"),
                    onOpenFolder = { nav.navigate("folder/$it") },
                    onOpenFile = openFile,
                    onBack = { nav.popBackStack() },
                )
            }
            composable(Tab.GALLERY.route) {
                GalleryScreen(
                    onOpenPhoto = { index -> nav.navigate("photo/gallery/$index") },
                    onOpenVideo = { f -> nav.navigate("video/${f.id}?title=${Uri.encode(f.name)}") },
                )
            }
            composable("photo/{source}/{index}") { e ->
                val index = e.arguments?.getString("index")?.toIntOrNull() ?: 0
                val galleryEntry = remember(e) {
                    if (e.arguments?.getString("source") == "gallery") {
                        runCatching { nav.getBackStackEntry(Tab.GALLERY.route) }.getOrNull()
                    } else {
                        null
                    }
                }
                val photos = if (galleryEntry != null) galleryPhotos(galleryEntry) else looseList
                PhotoViewerScreen(photos, index, onBack = { nav.popBackStack() })
            }
            composable("video/{id}?title={title}") { e ->
                VideoPlayerScreen(
                    fileId = e.arguments?.getString("id").orEmpty(),
                    title = e.arguments?.getString("title").orEmpty(),
                    onBack = { nav.popBackStack() },
                )
            }
            composable(Tab.TRANSFERS.route) { TransfersScreen() }
            composable(Tab.ACCOUNT.route) {
                AccountScreen(
                    onOpenSessions = { nav.navigate("sessions") },
                    onOpenActivity = { nav.navigate("activity") },
                    onOpenPassword = { nav.navigate("password") },
                    onOpenTrash = { nav.navigate("trash") },
                    onOpenAdmin = { nav.navigate("admin") },
                    onChangeServer = onChangeServer,
                    onOpenSection = { nav.navigate("settings/$it") },
                    onOpenProfile = { nav.navigate("profile") },
                    onOpenPhoneCleanup = { nav.navigate("phone-cleanup") },
                )
            }
            composable("profile") {
                ProfileScreen(onBack = { nav.popBackStack() }, onOpenPassword = { nav.navigate("password") })
            }
            composable("settings/{section}") { e ->
                AccountScreen(
                    onOpenSessions = { nav.navigate("sessions") },
                    onOpenActivity = { nav.navigate("activity") },
                    onOpenPassword = { nav.navigate("password") },
                    onOpenTrash = { nav.navigate("trash") },
                    onOpenAdmin = { nav.navigate("admin") },
                    onChangeServer = onChangeServer,
                    section = e.arguments?.getString("section"),
                    onBack = { nav.popBackStack() },
                )
            }
            composable(
                "phone?path={path}",
                arguments = listOf(navArgument("path") { defaultValue = "" }),
            ) { e ->
                PhoneFilesScreen(
                    path = e.arguments?.getString("path").orEmpty(),
                    onOpenFolder = { nav.navigate("phone?path=${Uri.encode(it)}") },
                    onOpenCleanup = { nav.navigate("phone-cleanup") },
                    onBack = { nav.popBackStack() },
                )
            }
            composable("phone-cleanup") { PhoneCleanupScreen(onBack = { nav.popBackStack() }) }
            composable("external") {
                ExternalScreen(
                    disk = null, path = "", title = null,
                    onOpenDisk = { d, label -> nav.navigate("external/${Uri.encode(d)}?path=&title=${Uri.encode(label)}") },
                    onOpenFolder = { _, _, _ -> },
                    onOpenPhoto = { _, _ -> },
                    onOpenVideo = { _, _ -> },
                    onBack = { nav.popBackStack() },
                )
            }
            composable(
                "external/{disk}?path={path}&title={title}",
                arguments = listOf(
                    navArgument("path") { defaultValue = "" },
                    navArgument("title") { defaultValue = "" },
                ),
            ) { e ->
                val disk = e.arguments?.getString("disk").orEmpty()
                ExternalScreen(
                    disk = disk,
                    path = e.arguments?.getString("path").orEmpty(),
                    title = e.arguments?.getString("title")?.ifBlank { null },
                    onOpenDisk = { _, _ -> },
                    onOpenFolder = { d, p, name ->
                        nav.navigate("external/${Uri.encode(d)}?path=${Uri.encode(p)}&title=${Uri.encode(name)}")
                    },
                    onOpenPhoto = { url, t -> nav.navigate("urlphoto?url=${Uri.encode(url)}&title=${Uri.encode(t)}") },
                    onOpenVideo = { url, t -> nav.navigate("urlvideo?url=${Uri.encode(url)}&title=${Uri.encode(t)}") },
                    onBack = { nav.popBackStack() },
                    onEjected = { if (!nav.popBackStack("external", inclusive = false)) nav.popBackStack() },
                )
            }
            composable(
                "urlphoto?url={url}&title={title}",
                arguments = listOf(navArgument("url") { defaultValue = "" }, navArgument("title") { defaultValue = "" }),
            ) { e ->
                UrlPhotoScreen(
                    url = e.arguments?.getString("url").orEmpty(),
                    title = e.arguments?.getString("title").orEmpty(),
                    onBack = { nav.popBackStack() },
                )
            }
            composable(
                "urlvideo?url={url}&title={title}",
                arguments = listOf(navArgument("url") { defaultValue = "" }, navArgument("title") { defaultValue = "" }),
            ) { e ->
                VideoPlayerScreen(
                    fileId = "",
                    title = e.arguments?.getString("title").orEmpty(),
                    onBack = { nav.popBackStack() },
                    url = e.arguments?.getString("url").orEmpty(),
                )
            }
            composable("sessions") { SessionsScreen(onBack = { nav.popBackStack() }) }
            composable("activity") { ActivityScreen(onBack = { nav.popBackStack() }) }
            composable("password") { ChangePasswordScreen(onBack = { nav.popBackStack() }) }
            composable("trash") { TrashScreen(onBack = { nav.popBackStack() }) }
            composable("admin") { AdminScreen(onBack = { nav.popBackStack() }) }
        }
    }
}

/** Daftar foto dari ViewModel galeri (tersimpan di back stack entry galeri) agar bisa digeser. */
@Composable
private fun galleryPhotos(owner: NavBackStackEntry): List<FileOut> {
    var list: List<FileOut> = emptyList()
    CompositionLocalProvider(LocalViewModelStoreOwner provides owner) {
        list = mediaListViewModel(video = false).items
    }
    return list
}

private fun NavHostController.switchTab(route: String) {
    navigate(route) {
        popUpTo(graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}
