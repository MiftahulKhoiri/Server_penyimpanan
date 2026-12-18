package id.serverpenyimpanan.android.ui.phone

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import android.webkit.MimeTypeMap
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import java.io.File

/** Akses penyimpanan HP (semua file). Android 11+: izin "Akses semua file"; Android 10: izin baca/tulis. */
object PhoneStorage {
    val root: File get() = Environment.getExternalStorageDirectory()

    fun hasAccess(context: Context): Boolean =
        if (Build.VERSION.SDK_INT >= 30) {
            Environment.isExternalStorageManager()
        } else {
            ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
        }

    /** Intent ke layar izin "Akses semua file" milik aplikasi ini (Android 11+). */
    fun accessSettingsIntent(context: Context): Intent =
        Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:${context.packageName}"))

    val legacyPermissions = arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE)

    /** Lokasi penyimpanan HP: memori internal (id "") dan kartu SD / USB OTG (id = nama folder di /storage). */
    data class Volume(val id: String, val label: String, val root: File)

    fun volumes(context: Context): List<Volume> {
        val list = mutableListOf(Volume("", "Memori internal", root))
        val manager = context.getSystemService(android.os.storage.StorageManager::class.java) ?: return list
        manager.storageVolumes.filter { it.isRemovable && it.state == Environment.MEDIA_MOUNTED }.forEach { v ->
            val dir = if (Build.VERSION.SDK_INT >= 30) v.directory else v.uuid?.let { File("/storage/$it") }
            if (dir != null && dir.canonicalPath != root.canonicalPath) {
                list += Volume(dir.name, v.getDescription(context) ?: "Kartu SD", dir)
            }
        }
        return list
    }

    /** Akar untuk path: "@<id>/..." = kartu SD /storage/<id>, selain itu memori internal. */
    private fun split(relative: String): Pair<File, String> {
        if (!relative.startsWith("@")) return root to relative
        val id = relative.drop(1).substringBefore("/")
        if (id.isBlank() || id.contains("..")) return root to ""
        return File("/storage", id) to relative.drop(1).substringAfter("/", "")
    }

    /** Path relatif (lihat [split]) → File; path di luar akarnya ditolak (kembali ke akar). */
    fun resolve(relative: String): File {
        val (volumeRoot, rest) = split(relative)
        val base = volumeRoot.canonicalFile
        val target = File(base, rest).canonicalFile
        return if (target.path == base.path || target.path.startsWith(base.path + File.separator)) target else base
    }

    fun relative(file: File): String {
        val path = file.canonicalFile
        val internal = root.canonicalFile
        if (path.path == internal.path || path.path.startsWith(internal.path + File.separator)) return path.relativeTo(internal).path
        val parts = path.path.removePrefix("/storage/").split("/", limit = 2)
        return "@" + parts[0] + (parts.getOrNull(1)?.let { "/$it" } ?: "")
    }

    /** Path untuk ditampilkan: "@1234-ABCD/DCIM" → "Kartu SD/DCIM". */
    fun displayPath(relative: String): String =
        if (relative.startsWith("@")) "Kartu SD" + relative.drop(1).substringAfter("/", "").let { if (it.isBlank()) "" else "/$it" } else relative

    fun mimeOf(file: File): String =
        MimeTypeMap.getSingleton().getMimeTypeFromExtension(file.extension.lowercase()) ?: "application/octet-stream"

    fun openIntent(context: Context, file: File): Intent {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
        return Intent(Intent.ACTION_VIEW).setDataAndType(uri, mimeOf(file)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }

    /** Folder yang dipindai "Kosongkan penyimpanan HP" (data aplikasi lain di Android/ tidak disentuh). */
    val cleanupFolders = listOf(
        Environment.DIRECTORY_DCIM, Environment.DIRECTORY_PICTURES, Environment.DIRECTORY_MOVIES,
        Environment.DIRECTORY_DOWNLOADS, Environment.DIRECTORY_DOCUMENTS, Environment.DIRECTORY_MUSIC,
    )
}
