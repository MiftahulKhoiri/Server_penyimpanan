package id.serverpenyimpanan.android

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import id.serverpenyimpanan.android.ui.common.DeepLinks
import id.serverpenyimpanan.android.work.UpdateCheckWorker
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.core.content.IntentCompat
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.lifecycleScope
import id.serverpenyimpanan.android.data.upload.UriChunkSource
import id.serverpenyimpanan.android.ui.AppRoot
import id.serverpenyimpanan.android.ui.common.toast
import id.serverpenyimpanan.android.ui.theme.PenyimpananTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) {
            handleShare(intent)
            handleOpen(intent)
        }
        askNotificationPermission()
        setContent {
            val style by container.settings.uiStyle.collectAsState()
            val font by container.settings.font.collectAsState()
            PenyimpananTheme(style, font) { AppRoot() }
        }
    }

    override fun onResume() {
        super.onResume()
        // Di rumah pakai IP lokal, di luar pakai Tailscale: pilih alamat yang bisa dijangkau.
        lifecycleScope.launch { container.autoSelectServer() }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleShare(intent)
        handleOpen(intent)
    }

    private val notificationPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    /** Android 13+: izin notifikasi untuk pemberitahuan pembaruan & progres transfer (ditanya sekali). */
    private fun askNotificationPermission() {
        if (Build.VERSION.SDK_INT < 33) return
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) return
        val prefs = getSharedPreferences("ui_flags", MODE_PRIVATE)
        if (prefs.getBoolean("asked_notifications", false)) return
        prefs.edit().putBoolean("asked_notifications", true).apply()
        notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    /** Notifikasi pembaruan: buka langsung layar Tentang & pembaruan. */
    private fun handleOpen(intent: Intent?) {
        if (intent?.getStringExtra(UpdateCheckWorker.EXTRA_OPEN) == UpdateCheckWorker.OPEN_UPDATE) {
            intent.removeExtra(UpdateCheckWorker.EXTRA_OPEN)
            DeepLinks.pending.value = "settings/tentang"
        }
    }

    /**
     * File yang dibagikan dari aplikasi lain ("Bagikan → Penyimpanan").
     * Izin baca URI hanya berlaku selama activity hidup, jadi file disalin dulu ke cache
     * lalu diunggah di latar belakang ke folder utama; salinan dihapus setelah selesai.
     */
    private fun handleShare(intent: Intent?) {
        val uris: List<Uri> = when (intent?.action) {
            Intent.ACTION_SEND -> listOfNotNull(IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java))
            Intent.ACTION_SEND_MULTIPLE ->
                IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
            else -> return
        }
        if (uris.isEmpty()) return
        val container = this.container
        if (container.tokens.current() == null || container.clientOrNull() == null) {
            toast("Login dulu sebelum membagikan file ke Penyimpanan")
            return
        }
        toast(if (uris.size == 1) "Menyiapkan upload…" else "Menyiapkan ${uris.size} file…")
        lifecycleScope.launch {
            var queued = 0
            for (uri in uris) {
                val copy = withContext(Dispatchers.IO) { runCatching { copyToCache(uri) }.getOrNull() } ?: continue
                container.transfers.enqueueUpload(
                    uri = Uri.fromFile(copy.first),
                    name = copy.second,
                    folderId = null,
                    size = copy.first.length(),
                    deleteAfter = true,
                )
                queued++
            }
            toast(if (queued == uris.size) "$queued file masuk antrean upload" else "$queued dari ${uris.size} file bisa diunggah")
        }
    }

    private fun copyToCache(uri: Uri): Pair<File, String> {
        val name = UriChunkSource.queryName(this, uri)
        val dir = File(cacheDir, "share").apply { mkdirs() }
        val target = File.createTempFile("share-", ".bin", dir)
        try {
            contentResolver.openInputStream(uri)!!.use { input -> target.outputStream().use { input.copyTo(it) } }
        } catch (e: Exception) {
            target.delete()
            throw e
        }
        return target to name
    }
}
