package id.serverpenyimpanan.android.ui.theme

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import androidx.annotation.DrawableRes
import androidx.annotation.ColorRes
import id.serverpenyimpanan.android.R

/** Ikon peluncur yang bisa dipilih; masing-masing satu activity-alias di AndroidManifest. */
enum class AppIcon(
    val alias: String,
    val title: String,
    @DrawableRes val foreground: Int,
    @ColorRes val background: Int,
) {
    KLASIK("LauncherKlasik", "Klasik", R.drawable.ic_launcher_foreground, R.color.ic_launcher_background),
    FOLDER("LauncherFolder", "Folder", R.drawable.ic_launcher_folder_foreground, R.color.ic_launcher_folder_background),
    SERVER("LauncherServer", "Server", R.drawable.ic_launcher_server_foreground, R.color.ic_launcher_server_background),
    FOTO("LauncherFoto", "Foto", R.drawable.ic_launcher_foto_foreground, R.color.ic_launcher_foto_background),
    ;

    fun component(context: Context) = ComponentName(context.packageName, "$NAMESPACE.$alias")

    companion object {
        private const val NAMESPACE = "id.serverpenyimpanan.android"

        /** Ikon yang sedang aktif (alias yang enabled; default manifest: Klasik). */
        fun current(context: Context): AppIcon {
            val pm = context.packageManager
            return entries.firstOrNull { icon ->
                when (pm.getComponentEnabledSetting(icon.component(context))) {
                    PackageManager.COMPONENT_ENABLED_STATE_ENABLED -> true
                    PackageManager.COMPONENT_ENABLED_STATE_DEFAULT -> icon == KLASIK
                    else -> false
                }
            } ?: KLASIK
        }

        /**
         * Aktifkan [icon] lalu matikan yang lain (urutan ini mencegah aplikasi sesaat tanpa ikon).
         * Launcher butuh beberapa detik untuk memperbarui ikon di layar utama.
         */
        fun set(context: Context, icon: AppIcon) {
            val pm = context.packageManager
            pm.setComponentEnabledSetting(
                icon.component(context),
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                PackageManager.DONT_KILL_APP,
            )
            entries.filter { it != icon }.forEach {
                pm.setComponentEnabledSetting(
                    it.component(context),
                    PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                    PackageManager.DONT_KILL_APP,
                )
            }
        }
    }
}
