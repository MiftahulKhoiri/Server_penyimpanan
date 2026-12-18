package id.serverpenyimpanan.android.work

import android.Manifest
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import id.serverpenyimpanan.android.BuildConfig
import id.serverpenyimpanan.android.MainActivity
import id.serverpenyimpanan.android.PenyimpananApp
import id.serverpenyimpanan.android.R
import id.serverpenyimpanan.android.data.update.AppUpdater
import java.util.concurrent.TimeUnit

/** Cek rilis APK baru secara berkala; bila ada, tampilkan notifikasi yang membuka layar pembaruan. */
class UpdateCheckWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val release = runCatching {
            AppUpdater(userAgent = "Penyimpanan-Android/${BuildConfig.VERSION_NAME}").latest()
        }.getOrElse { return Result.success() }
        if (release.build <= BuildConfig.VERSION_CODE) return Result.success()
        val prefs = applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (prefs.getInt(KEY_NOTIFIED, 0) >= release.build) return Result.success()
        if (notify(applicationContext, release.build)) prefs.edit().putInt(KEY_NOTIFIED, release.build).apply()
        return Result.success()
    }

    companion object {
        private const val WORK_NAME = "update-check"
        private const val PREFS = "update_check"
        private const val KEY_NOTIFIED = "notified_build"
        private const val NOTIFICATION_ID = 4201
        const val EXTRA_OPEN = "open"
        const val OPEN_UPDATE = "update"

        fun schedule(context: Context) {
            if (BuildConfig.DEBUG) return
            val request = PeriodicWorkRequestBuilder<UpdateCheckWorker>(6, TimeUnit.HOURS)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.KEEP, request)
        }

        private fun notify(context: Context, build: Int): Boolean {
            if (android.os.Build.VERSION.SDK_INT >= 33 &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) {
                return false
            }
            val intent = Intent(context, MainActivity::class.java)
                .putExtra(EXTRA_OPEN, OPEN_UPDATE)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            val pending = PendingIntent.getActivity(
                context, NOTIFICATION_ID, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            val notification = NotificationCompat.Builder(context, PenyimpananApp.CHANNEL_UPDATES)
                .setSmallIcon(android.R.drawable.stat_sys_download_done)
                .setContentTitle("Pembaruan ${context.getString(R.string.app_name)} tersedia")
                .setContentText("Build #$build siap dipasang. Ketuk untuk memperbarui.")
                .setContentIntent(pending)
                .setAutoCancel(true)
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .build()
            return try {
                NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, notification)
                true
            } catch (_: SecurityException) {
                false
            }
        }
    }
}
