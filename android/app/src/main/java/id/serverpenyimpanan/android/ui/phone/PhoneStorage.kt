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

    /** Path relatif dari akar penyimpanan HP; kosong = akar. Path di luar akar ditolak. */
    fun resolve(relative: String): File {
        val base = root.canonicalFile
        val target = File(base, relative).canonicalFile
        return if (target.path == base.path || target.path.startsWith(base.path + File.separator)) target else base
    }

    fun relative(file: File): String = file.canonicalFile.relativeTo(root.canonicalFile).path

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
