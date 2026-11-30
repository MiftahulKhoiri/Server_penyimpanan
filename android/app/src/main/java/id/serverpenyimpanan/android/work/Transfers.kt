package id.serverpenyimpanan.android.work

import android.Manifest
import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.workDataOf
import id.serverpenyimpanan.android.PenyimpananApp
import id.serverpenyimpanan.android.container
import id.serverpenyimpanan.android.data.api.FileOut
import id.serverpenyimpanan.android.data.api.apiCall
import id.serverpenyimpanan.android.data.settings.BackupSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.util.UUID
import java.util.concurrent.TimeUnit

/** Satu baris di layar Transfer. */
data class TransferItem(
    val id: UUID,
    val kind: String,
    val name: String,
    val state: WorkInfo.State,
    val sent: Long,
    val total: Long,
    val error: String?,
    /** Upload dijeda pengguna (bisa dilanjutkan). */
    val paused: Boolean = false,
) {
    val finished: Boolean get() = state.isFinished && !paused
    val active: Boolean get() = !paused && !state.isFinished
    val isUpload: Boolean get() = kind != Transfers.KIND_DOWNLOAD
    val canPause: Boolean get() = isUpload && active
    val progress: Float get() = if (total > 0) (sent.toFloat() / total).coerceIn(0f, 1f) else 0f
}

/** Antrean upload/unduh di WorkManager: tetap berjalan saat aplikasi ditutup & lanjut setelah reboot. */
class Transfers(context: Context) {
    private val appContext = context.applicationContext
    private val work = WorkManager.getInstance(appContext)
    private val jobs = UploadJobStore(appContext)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val anyNetwork = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

    fun enqueueUpload(
        uri: Uri,
        name: String,
        folderId: String?,
        size: Long? = null,
        deleteAfter: Boolean = false,
        constraints: Constraints = anyNetwork,
        uniqueName: String? = null,
        skipIfDuplicate: Boolean = false,
        kind: String = KIND_UPLOAD,
    ) {
        enqueueJob(
            UploadJob(
                uri = uri.toString(),
                name = name,
                folderId = folderId,
                size = size,
                deleteAfter = deleteAfter,
                skipDuplicate = skipIfDuplicate,
                kind = kind,
                uniqueName = uniqueName,
                network = constraints.requiredNetworkType.name,
                charging = constraints.requiresCharging(),
            ),
        )
    }

    private fun enqueueJob(job: UploadJob): UUID {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(runCatching { NetworkType.valueOf(job.network) }.getOrDefault(NetworkType.CONNECTED))
            .setRequiresCharging(job.charging)
            .build()
        val request = OneTimeWorkRequestBuilder<UploadWorker>()
            .setInputData(
                workDataOf(
                    UploadWorker.IN_URI to job.uri,
                    UploadWorker.IN_NAME to job.name,
                    UploadWorker.IN_FOLDER to job.folderId,
                    UploadWorker.IN_SIZE to (job.size ?: -1L),
                    UploadWorker.IN_DELETE_AFTER to job.deleteAfter,
                    UploadWorker.IN_SKIP_DUPLICATE to job.skipDuplicate,
                    KEY_KIND to job.kind,
                    KEY_NAME to job.name,
                ),
            )
            .setConstraints(constraints)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .addTag(TAG_TRANSFER)
            .addTag(job.kind)
            .build()
        jobs.put(request.id, job.copy(status = UploadJob.ACTIVE, createdAt = System.currentTimeMillis()))
        if (job.uniqueName != null) {
            work.enqueueUniqueWork(job.uniqueName, ExistingWorkPolicy.KEEP, request)
        } else {
            work.enqueue(request)
        }
        return request.id
    }

    fun enqueueDownload(file: FileOut) {
        val request = OneTimeWorkRequestBuilder<DownloadWorker>()
            .setInputData(
                workDataOf(
                    DownloadWorker.IN_FILE_ID to file.id,
                    DownloadWorker.IN_NAME to file.name,
                    DownloadWorker.IN_MIME to file.mimeType,
                    DownloadWorker.IN_SIZE to file.sizeBytes,
                    DownloadWorker.IN_SHA256 to file.sha256,
                    KEY_KIND to KIND_DOWNLOAD,
                    KEY_NAME to file.name,
                ),
            )
            .setConstraints(anyNetwork)
            .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .addTag(TAG_TRANSFER)
            .addTag(KIND_DOWNLOAD)
            .build()
        work.enqueue(request)
    }

    fun scheduleAutoBackup(settings: BackupSettings) {
        if (!settings.enabled) {
            work.cancelUniqueWork(AUTO_BACKUP)
            return
        }
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(if (settings.wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED)
            .setRequiresCharging(settings.chargingOnly)
            .setRequiresBatteryNotLow(true)
            .build()
        val request = PeriodicWorkRequestBuilder<AutoBackupWorker>(1, TimeUnit.HOURS)
            .setConstraints(constraints)
            .build()
        work.enqueueUniquePeriodicWork(AUTO_BACKUP, ExistingPeriodicWorkPolicy.UPDATE, request)
    }

    fun runBackupNow() {
        val request = OneTimeWorkRequestBuilder<AutoBackupWorker>()
            .setConstraints(anyNetwork)
            .build()
        work.enqueueUniqueWork("$AUTO_BACKUP-now", ExistingWorkPolicy.REPLACE, request)
    }

    /** Dipanggil UploadWorker setelah tahu kunci resume-nya (untuk membatalkan sesi di server). */
    internal fun rememberUploadKey(id: UUID, key: String) {
        jobs.update(id) { if (it.uploadKey == key) it else it.copy(uploadKey = key) }
    }

    /**
     * Jeda upload: work dihentikan, tapi sesi upload di server & upload_id lokal DIBIARKAN,
     * sehingga saat dilanjutkan pengiriman mulai dari chunk terakhir yang diterima server.
     */
    fun pause(id: UUID): Job = scope.launch {
        val job = jobs.get(id) ?: return@launch
        if (job.status != UploadJob.ACTIVE) return@launch
        val info = work.getWorkInfoByIdFlow(id).first()
        if (info != null && info.state.isFinished) return@launch
        val progress = info?.progress
        jobs.put(
            id,
            job.copy(
                status = UploadJob.PAUSED,
                sent = progress?.getLong(KEY_SENT, job.sent) ?: job.sent,
                total = progress?.getLong(KEY_TOTAL, 0)?.takeIf { it > 0 } ?: job.size ?: job.total,
            ),
        )
        work.cancelWorkById(id)
        notifyPaused(id, job.name)
    }

    /** Lanjutkan upload yang dijeda (work baru; uploader meneruskan sesi server yang sama). */
    fun resume(id: UUID) {
        val job = jobs.get(id)?.takeIf { it.status == UploadJob.PAUSED } ?: return
        // Catatan lama ditandai RESUMED agar WorkInfo lama (CANCELLED) tidak muncul di daftar.
        jobs.put(id, job.copy(status = UploadJob.RESUMED))
        enqueueJob(job)
        dismissPaused(id)
    }

    /** Batalkan upload/unduhan. Untuk upload, sesi di server ikut dibatalkan & file sementara dihapus. */
    fun cancel(id: UUID): Job {
        val job = jobs.get(id)
        if (job != null) jobs.put(id, job.copy(status = UploadJob.CANCELLED))
        work.cancelWorkById(id)
        dismissPaused(id)
        return scope.launch { if (job != null) discardUpload(job) }
    }

    private suspend fun discardUpload(job: UploadJob) {
        val key = job.uploadKey ?: job.size?.let { "${job.uri}|$it|${job.folderId.orEmpty()}" }
        if (key != null) {
            val app = appContext.container
            app.uploadState.get(key)?.let { uploadId ->
                withTimeoutOrNull(8_000) {
                    runCatching { apiCall { app.client().transferApi.cancelUpload(uploadId) } }
                }
            }
            app.uploadState.remove(key)
        }
        val uri = Uri.parse(job.uri)
        if (job.deleteAfter && uri.scheme == "file") uri.path?.let { File(it).delete() }
    }

    fun clearFinished() {
        work.pruneWork()
        val now = System.currentTimeMillis()
        jobs.all().forEach { (id, job) ->
            if (job.status == UploadJob.CANCELLED || job.status == UploadJob.RESUMED) jobs.remove(id)
            else if (job.status == UploadJob.ACTIVE && now - job.createdAt > STALE_MS) {
                // Catatan upload yang sudah selesai; yang masih berjalan dicek ulang di [items].
                scope.launch {
                    val info = work.getWorkInfoByIdFlow(id).first()
                    if (info == null || info.state.isFinished) jobs.remove(id)
                }
            }
        }
    }

    val items: Flow<List<TransferItem>> = combine(work.getWorkInfosByTagFlow(TAG_TRANSFER), jobs.version) { infos, _ ->
        val records = jobs.all()
        val byId = infos.associateBy { it.id }
        val result = mutableListOf<TransferItem>()
        val stale = mutableListOf<UUID>()
        for (info in infos) {
            val job = records[info.id]
            if (job != null && (job.status == UploadJob.PAUSED || job.status == UploadJob.RESUMED)) {
                when (info.state) {
                    WorkInfo.State.CANCELLED -> continue // ditampilkan dari catatan jeda / sudah diganti work baru
                    WorkInfo.State.SUCCEEDED, WorkInfo.State.FAILED -> stale += info.id // selesai sebelum sempat dijeda
                    else -> Unit
                }
            }
            result += info.toItem()
        }
        val now = System.currentTimeMillis()
        for ((id, job) in records) {
            val info = byId[id]
            when {
                job.status == UploadJob.PAUSED && (info == null || info.state == WorkInfo.State.CANCELLED) ->
                    result += TransferItem(
                        id = id, kind = job.kind, name = job.name, state = WorkInfo.State.CANCELLED,
                        sent = job.sent, total = job.total, error = null, paused = true,
                    )
                job.status != UploadJob.PAUSED && info == null && now - job.createdAt > STALE_MS -> stale += id
            }
        }
        if (stale.isNotEmpty()) scope.launch { stale.forEach { jobs.remove(it); dismissPaused(it) } }
        result.sortedWith(
            compareBy<TransferItem> { if (it.active) 0 else if (it.paused) 1 else 2 }.thenByDescending { it.id.toString() },
        )
    }

    private fun WorkInfo.toItem(): TransferItem = TransferItem(
        id = id,
        kind = if (tags.contains(KIND_DOWNLOAD)) KIND_DOWNLOAD else if (tags.contains(KIND_BACKUP)) KIND_BACKUP else KIND_UPLOAD,
        name = progress.getString(KEY_NAME) ?: outputData.getString(KEY_NAME) ?: "",
        state = state,
        sent = progress.getLong(KEY_SENT, if (state == WorkInfo.State.SUCCEEDED) outputData.getLong(KEY_TOTAL, 0) else 0),
        total = progress.getLong(KEY_TOTAL, outputData.getLong(KEY_TOTAL, 0)),
        error = outputData.getString(KEY_ERROR),
    )

    // ---------------- Notifikasi "Upload dijeda" ----------------

    @SuppressLint("MissingPermission")
    private fun notifyPaused(id: UUID, name: String) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(appContext, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        val open = appContext.packageManager.getLaunchIntentForPackage(appContext.packageName)?.let {
            PendingIntent.getActivity(appContext, 0, it, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        }
        val notification = NotificationCompat.Builder(appContext, PenyimpananApp.CHANNEL_TRANSFERS)
            .setSmallIcon(android.R.drawable.ic_media_pause)
            .setContentTitle("Upload dijeda")
            .setContentText(name)
            .setContentIntent(open)
            .addAction(
                android.R.drawable.ic_media_play, "Lanjutkan",
                TransferActionReceiver.pendingIntent(appContext, TransferActionReceiver.ACTION_RESUME, id),
            )
            .addAction(
                android.R.drawable.ic_menu_close_clear_cancel, "Batal",
                TransferActionReceiver.pendingIntent(appContext, TransferActionReceiver.ACTION_CANCEL, id),
            )
            .setSilent(true)
            .build()
        runCatching { NotificationManagerCompat.from(appContext).notify(pausedNotificationId(id), notification) }
    }

    private fun dismissPaused(id: UUID) {
        runCatching { NotificationManagerCompat.from(appContext).cancel(pausedNotificationId(id)) }
    }

    /** Beda dari id notifikasi progres worker (id.hashCode()) agar tidak ikut dihapus WorkManager. */
    private fun pausedNotificationId(id: UUID) = id.hashCode() xor 0x5A5A5A5A

    companion object {
        const val TAG_TRANSFER = "transfer"
        const val KIND_UPLOAD = "upload"
        const val KIND_DOWNLOAD = "download"
        const val KIND_BACKUP = "backup-upload"
        const val AUTO_BACKUP = "auto-backup"
        const val KEY_KIND = "kind"
        const val KEY_NAME = "name"
        const val KEY_SENT = "sent"
        const val KEY_TOTAL = "total"
        const val KEY_ERROR = "error"
        const val KEY_FILE_ID = "file_id"

        /** Catatan tanpa WorkInfo lebih lama dari ini dianggap sisa (bukan work yang baru diantrekan). */
        private const val STALE_MS = 60_000L
    }
}
