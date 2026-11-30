package id.serverpenyimpanan.android.work

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONObject
import java.util.UUID

/**
 * Catatan satu upload di antrean. WorkInfo tidak menyimpan data input, jadi parameter upload
 * dicatat di sini agar upload yang DIJEDA bisa dilanjutkan lagi (worker baru, sesi server sama).
 */
internal data class UploadJob(
    val uri: String,
    val name: String,
    val folderId: String?,
    val size: Long?,
    val deleteAfter: Boolean,
    val skipDuplicate: Boolean,
    val kind: String,
    val uniqueName: String?,
    val network: String,
    val charging: Boolean,
    /** Kunci resume di UploadStateStore (diisi worker), dipakai untuk membatalkan sesi di server. */
    val uploadKey: String? = null,
    val status: String = ACTIVE,
    /** Progres terakhir saat dijeda (untuk ditampilkan). */
    val sent: Long = 0,
    val total: Long = 0,
    val createdAt: Long = System.currentTimeMillis(),
) {
    fun toJson(): String = JSONObject().apply {
        put("uri", uri)
        put("name", name)
        folderId?.let { put("folder_id", it) }
        size?.let { put("size", it) }
        put("delete_after", deleteAfter)
        put("skip_duplicate", skipDuplicate)
        put("kind", kind)
        uniqueName?.let { put("unique_name", it) }
        put("network", network)
        put("charging", charging)
        uploadKey?.let { put("upload_key", it) }
        put("status", status)
        put("sent", sent)
        put("total", total)
        put("created_at", createdAt)
    }.toString()

    companion object {
        /** Sedang di antrean / berjalan. */
        const val ACTIVE = "active"
        /** Dijeda pengguna: work dibatalkan, sesi upload di server dibiarkan agar bisa dilanjutkan. */
        const val PAUSED = "paused"
        /** Sudah dilanjutkan dengan work baru; WorkInfo lama (CANCELLED) disembunyikan. */
        const val RESUMED = "resumed"
        /** Dibatalkan pengguna. */
        const val CANCELLED = "cancelled"

        fun fromJson(text: String): UploadJob? = runCatching {
            val o = JSONObject(text)
            UploadJob(
                uri = o.getString("uri"),
                name = o.getString("name"),
                folderId = o.optString("folder_id").takeIf { o.has("folder_id") },
                size = if (o.has("size")) o.getLong("size") else null,
                deleteAfter = o.optBoolean("delete_after"),
                skipDuplicate = o.optBoolean("skip_duplicate"),
                kind = o.optString("kind", Transfers.KIND_UPLOAD),
                uniqueName = o.optString("unique_name").takeIf { o.has("unique_name") },
                network = o.optString("network", "CONNECTED"),
                charging = o.optBoolean("charging"),
                uploadKey = o.optString("upload_key").takeIf { o.has("upload_key") },
                status = o.optString("status", ACTIVE),
                sent = o.optLong("sent"),
                total = o.optLong("total"),
                createdAt = o.optLong("created_at"),
            )
        }.getOrNull()
    }
}

/** Penyimpanan [UploadJob] per id work (SharedPreferences, bertahan walau aplikasi ditutup). */
internal class UploadJobStore(context: Context) {
    private val prefs = context.getSharedPreferences("upload_jobs", Context.MODE_PRIVATE)
    private val _version = MutableStateFlow(0)

    /** Naik setiap ada perubahan, agar daftar Transfer ikut diperbarui. */
    val version: StateFlow<Int> = _version.asStateFlow()

    @Synchronized
    fun get(id: UUID): UploadJob? = prefs.getString(id.toString(), null)?.let { UploadJob.fromJson(it) }

    @Synchronized
    fun put(id: UUID, job: UploadJob) {
        prefs.edit().putString(id.toString(), job.toJson()).apply()
        _version.update { it + 1 }
    }

    @Synchronized
    fun update(id: UUID, transform: (UploadJob) -> UploadJob): UploadJob? {
        val current = get(id) ?: return null
        return transform(current).also { put(id, it) }
    }

    @Synchronized
    fun remove(id: UUID) {
        if (!prefs.contains(id.toString())) return
        prefs.edit().remove(id.toString()).apply()
        _version.update { it + 1 }
    }

    @Synchronized
    fun all(): Map<UUID, UploadJob> = prefs.all.mapNotNull { (key, value) ->
        val id = runCatching { UUID.fromString(key) }.getOrNull() ?: return@mapNotNull null
        val job = (value as? String)?.let { UploadJob.fromJson(it) } ?: return@mapNotNull null
        id to job
    }.toMap()
}
