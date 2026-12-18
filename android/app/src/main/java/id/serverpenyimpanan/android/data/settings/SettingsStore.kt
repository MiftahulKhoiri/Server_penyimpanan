package id.serverpenyimpanan.android.data.settings

import android.content.Context
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class BackupSettings(
    val enabled: Boolean = false,
    val includeVideos: Boolean = true,
    val wifiOnly: Boolean = true,
    val chargingOnly: Boolean = false,
    val folderId: String? = null,
    val folderName: String = "Backup HP",
)

/** Gaya tampilan aplikasi, dipilih di Pengaturan > Tampilan. */
enum class UiStyle(val key: String, val title: String, val description: String) {
    SISTEM("sistem", "Ikuti sistem", "Warna mengikuti wallpaper HP (Material You), terang/gelap mengikuti HP"),
    BERSIH("bersih", "Bersih & terang", "Putih dengan aksen biru, sudut membulat"),
    GELAP("gelap", "Gelap modern", "Selalu gelap dengan aksen hijau toska dan menu bawah melayang"),
    GALERI("galeri", "Galeri dulu", "Krem hangat dengan aksen oranye, Galeri di urutan kedua menu bawah"),
    ;

    companion object {
        fun fromKey(key: String?): UiStyle = entries.firstOrNull { it.key == key } ?: SISTEM
    }
}

/** Jenis huruf aplikasi (font bawaan Android, tidak perlu unduh). */
enum class FontChoice(val key: String, val title: String, val description: String) {
    BAWAAN("bawaan", "Bawaan", "Huruf standar Android (Roboto)"),
    RINGKAS("ringkas", "Ringkas", "Lebih rapat, muat lebih banyak teks"),
    SERIF("serif", "Serif", "Berkaki seperti huruf buku/koran"),
    MONO("mono", "Monospace", "Lebar huruf sama, gaya mesin ketik"),
    SAMBUNG("sambung", "Sambung", "Gaya tulisan tangan"),
    ;

    companion object {
        fun fromKey(key: String?): FontChoice = entries.firstOrNull { it.key == key } ?: BAWAAN
    }
}

/** Ukuran huruf aplikasi, dikalikan ke semua gaya teks. */
enum class FontScale(val key: String, val title: String, val factor: Float) {
    KECIL("kecil", "Kecil", 0.88f),
    NORMAL("normal", "Normal", 1.0f),
    BESAR("besar", "Besar", 1.12f),
    SANGAT_BESAR("sangat_besar", "Sangat besar", 1.25f),
    ;

    companion object {
        fun fromKey(key: String?): FontScale = entries.firstOrNull { it.key == key } ?: NORMAL
    }
}

data class FontSettings(
    val choice: FontChoice = FontChoice.BAWAAN,
    val scale: FontScale = FontScale.NORMAL,
    val bold: Boolean = false,
)

/** Cara menampilkan isi folder di layar Berkas. */
enum class FileLayout(val key: String, val title: String) {
    DAFTAR("daftar", "Daftar"),
    RINGKAS("ringkas", "Ringkas"),
    GRID("grid", "Grid"),
    ;

    companion object {
        fun fromKey(key: String?): FileLayout = entries.firstOrNull { it.key == key } ?: DAFTAR
    }
}

/** Urutan media di Galeri. */
enum class GallerySort(val key: String, val title: String, val sortField: String, val order: String) {
    TERBARU("terbaru", "Terbaru", "created_at", "desc"),
    TERLAMA("terlama", "Terlama", "created_at", "asc"),
    NAMA("nama", "Nama (A–Z)", "name", "asc"),
    TERBESAR("terbesar", "Terbesar", "size", "desc"),
    TERKECIL("terkecil", "Terkecil", "size", "asc"),
    ;

    /** Pengelompokan per tanggal hanya masuk akal bila diurutkan menurut tanggal. */
    val byDate: Boolean get() = sortField == "created_at"

    companion object {
        fun fromKey(key: String?): GallerySort = entries.firstOrNull { it.key == key } ?: TERBARU
    }
}

/** Ukuran/tampilan media di Galeri. */
enum class GalleryLayout(val key: String, val title: String, val cellDp: Int) {
    KECIL("kecil", "Grid kecil", 80),
    SEDANG("sedang", "Grid sedang", 110),
    BESAR("besar", "Grid besar", 170),
    DAFTAR("daftar", "Daftar", 0),
    ;

    companion object {
        fun fromKey(key: String?): GalleryLayout = entries.firstOrNull { it.key == key } ?: SEDANG
    }
}

/** Setelan non-rahasia (alamat server, backup otomatis). Token ada di TokenStore terenkripsi. */
class SettingsStore(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    private val serverState = MutableStateFlow(prefs.getString(K_SERVER, null))
    val serverUrl: StateFlow<String?> = serverState.asStateFlow()

    private val backupState = MutableStateFlow(loadBackup())
    val backup: StateFlow<BackupSettings> = backupState.asStateFlow()

    private val uiStyleState = MutableStateFlow(UiStyle.fromKey(prefs.getString(K_UI_STYLE, null)))
    val uiStyle: StateFlow<UiStyle> = uiStyleState.asStateFlow()

    fun setUiStyle(style: UiStyle) {
        prefs.edit().putString(K_UI_STYLE, style.key).apply()
        uiStyleState.value = style
    }

    private val fontState = MutableStateFlow(
        FontSettings(
            choice = FontChoice.fromKey(prefs.getString(K_FONT, null)),
            scale = FontScale.fromKey(prefs.getString(K_FONT_SCALE, null)),
            bold = prefs.getBoolean(K_FONT_BOLD, false),
        ),
    )
    val font: StateFlow<FontSettings> = fontState.asStateFlow()

    fun setFont(font: FontSettings) {
        prefs.edit()
            .putString(K_FONT, font.choice.key)
            .putString(K_FONT_SCALE, font.scale.key)
            .putBoolean(K_FONT_BOLD, font.bold)
            .apply()
        fontState.value = font
    }

    private val fileSortState = MutableStateFlow(prefs.getString(K_FILE_SORT, null))
    /** Kunci urutan file (nama enum SortOption di layar Berkas); null = bawaan. */
    val fileSort: StateFlow<String?> = fileSortState.asStateFlow()

    fun setFileSort(key: String) {
        prefs.edit().putString(K_FILE_SORT, key).apply()
        fileSortState.value = key
    }

    private val fileLayoutState = MutableStateFlow(FileLayout.fromKey(prefs.getString(K_FILE_LAYOUT, null)))
    val fileLayout: StateFlow<FileLayout> = fileLayoutState.asStateFlow()

    fun setFileLayout(layout: FileLayout) {
        prefs.edit().putString(K_FILE_LAYOUT, layout.key).apply()
        fileLayoutState.value = layout
    }

    private val gallerySortState = MutableStateFlow(GallerySort.fromKey(prefs.getString(K_GALLERY_SORT, null)))
    val gallerySort: StateFlow<GallerySort> = gallerySortState.asStateFlow()

    fun setGallerySort(sort: GallerySort) {
        prefs.edit().putString(K_GALLERY_SORT, sort.key).apply()
        gallerySortState.value = sort
    }

    private val galleryLayoutState = MutableStateFlow(GalleryLayout.fromKey(prefs.getString(K_GALLERY_LAYOUT, null)))
    val galleryLayout: StateFlow<GalleryLayout> = galleryLayoutState.asStateFlow()

    fun setGalleryLayout(layout: GalleryLayout) {
        prefs.edit().putString(K_GALLERY_LAYOUT, layout.key).apply()
        galleryLayoutState.value = layout
    }

    fun setServerUrl(url: String) {
        prefs.edit().putString(K_SERVER, url).apply()
        serverState.value = url
    }

    private val addressesState = MutableStateFlow(
        prefs.getString(K_SERVER_ADDRESSES, null)?.split("\n")?.filter { it.isNotBlank() }
            ?: listOfNotNull(prefs.getString(K_SERVER, null)),
    )
    /** Semua alamat server yang disimpan (mis. lokal + Tailscale), urut prioritas. */
    val serverAddresses: StateFlow<List<String>> = addressesState.asStateFlow()

    private val autoSwitchState = MutableStateFlow(prefs.getBoolean(K_SERVER_AUTO, false))
    /** true = aplikasi berpindah sendiri ke alamat yang bisa dijangkau; false = pakai pilihan pengguna. */
    val serverAutoSwitch: StateFlow<Boolean> = autoSwitchState.asStateFlow()

    fun setServerAutoSwitch(on: Boolean) {
        prefs.edit().putBoolean(K_SERVER_AUTO, on).apply()
        autoSwitchState.value = on
    }

    fun setServerAddresses(list: List<String>) {
        val clean = list.distinct()
        prefs.edit().putString(K_SERVER_ADDRESSES, clean.joinToString("\n")).apply()
        addressesState.value = clean
    }

    fun updateBackup(transform: (BackupSettings) -> BackupSettings) {
        val next = transform(backupState.value)
        prefs.edit()
            .putBoolean(K_B_ENABLED, next.enabled)
            .putBoolean(K_B_VIDEOS, next.includeVideos)
            .putBoolean(K_B_WIFI, next.wifiOnly)
            .putBoolean(K_B_CHARGING, next.chargingOnly)
            .putString(K_B_FOLDER_ID, next.folderId)
            .putString(K_B_FOLDER_NAME, next.folderName)
            .apply()
        backupState.value = next
    }

    /** Batas waktu (detik, MediaStore DATE_ADDED) media terakhir yang sudah diantrekan backup. */
    var backupWatermark: Long
        get() = prefs.getLong(K_B_WATERMARK, 0L)
        set(value) = prefs.edit().putLong(K_B_WATERMARK, value).apply()

    var deviceName: String
        get() = prefs.getString(K_DEVICE, null) ?: (android.os.Build.MODEL ?: "Android")
        set(value) = prefs.edit().putString(K_DEVICE, value).apply()

    private fun loadBackup() = BackupSettings(
        enabled = prefs.getBoolean(K_B_ENABLED, false),
        includeVideos = prefs.getBoolean(K_B_VIDEOS, true),
        wifiOnly = prefs.getBoolean(K_B_WIFI, true),
        chargingOnly = prefs.getBoolean(K_B_CHARGING, false),
        folderId = prefs.getString(K_B_FOLDER_ID, null),
        folderName = prefs.getString(K_B_FOLDER_NAME, "Backup HP") ?: "Backup HP",
    )

    companion object {
        private const val K_SERVER = "server_url"
        private const val K_SERVER_ADDRESSES = "server_addresses"
        private const val K_SERVER_AUTO = "server_auto_switch"

        /** Nama mudah dibaca untuk alamat ke-[index]: Lokal / Tailscale. */
        fun addressLabel(url: String, index: Int): String {
            val host = url.substringAfter("://").substringBefore("/").substringBefore(":")
            return when {
                host.endsWith(".ts.net") || host.startsWith("100.") -> "Tailscale"
                index == 0 -> "Lokal"
                else -> "Cadangan"
            }
        }
        private const val K_DEVICE = "device_name"
        private const val K_UI_STYLE = "ui_style"
        private const val K_FONT = "font"
        private const val K_FONT_SCALE = "font_scale"
        private const val K_FONT_BOLD = "font_bold"
        private const val K_FILE_SORT = "file_sort"
        private const val K_FILE_LAYOUT = "file_layout"
        private const val K_GALLERY_SORT = "gallery_sort"
        private const val K_GALLERY_LAYOUT = "gallery_layout"
        private const val K_B_ENABLED = "backup_enabled"
        private const val K_B_VIDEOS = "backup_videos"
        private const val K_B_WIFI = "backup_wifi_only"
        private const val K_B_CHARGING = "backup_charging_only"
        private const val K_B_FOLDER_ID = "backup_folder_id"
        private const val K_B_FOLDER_NAME = "backup_folder_name"
        private const val K_B_WATERMARK = "backup_watermark"

        /** "192.168.1.10:8000" -> "http://192.168.1.10:8000"; buang "/" dan "/api/v1" di akhir. */
        /** Port bawaan Server_penyimpanan; ditambahkan bila pengguna hanya mengetik IP/nama host. */
        const val DEFAULT_PORT = 8000

        fun normalizeServerUrl(input: String): String? {
            var url = input.trim()
            if (url.isEmpty()) return null
            if (!url.startsWith("http://") && !url.startsWith("https://")) url = "http://$url"
            url = url.trimEnd('/')
            if (url.endsWith("/api/v1")) url = url.removeSuffix("/api/v1")
            val parsed = url.toHttpUrlOrNull() ?: return null
            if (parsed.host.isBlank()) return null
            // Port ditulis eksplisit? (bagian host setelah "://" sampai "/" berisi ":angka")
            val authority = url.substringAfter("://").substringBefore("/")
            val explicitPort = Regex(""":\d+$""").containsMatchIn(authority.substringAfterLast("]"))
            val effective = if (!explicitPort && parsed.scheme == "http") DEFAULT_PORT else parsed.port
            val port = if (effective != HttpUrl.defaultPort(parsed.scheme)) ":$effective" else ""
            return "${parsed.scheme}://${parsed.host}$port${parsed.encodedPath.trimEnd('/')}"
        }
    }
}
