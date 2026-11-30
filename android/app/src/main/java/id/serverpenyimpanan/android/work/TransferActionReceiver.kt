package id.serverpenyimpanan.android.work

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import id.serverpenyimpanan.android.container
import java.util.UUID

/** Tombol Jeda / Lanjutkan / Batal di notifikasi upload. */
class TransferActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getStringExtra(EXTRA_ID)?.let { runCatching { UUID.fromString(it) }.getOrNull() } ?: return
        val transfers = context.container.transfers
        val pending = goAsync()
        val job = when (intent.action) {
            ACTION_PAUSE -> transfers.pause(id)
            ACTION_CANCEL -> transfers.cancel(id)
            ACTION_RESUME -> {
                transfers.resume(id)
                null
            }
            else -> null
        }
        if (job == null) pending.finish() else job.invokeOnCompletion { pending.finish() }
    }

    companion object {
        const val ACTION_PAUSE = "id.serverpenyimpanan.android.action.PAUSE_UPLOAD"
        const val ACTION_RESUME = "id.serverpenyimpanan.android.action.RESUME_UPLOAD"
        const val ACTION_CANCEL = "id.serverpenyimpanan.android.action.CANCEL_UPLOAD"
        private const val EXTRA_ID = "work_id"

        fun pendingIntent(context: Context, action: String, id: UUID): PendingIntent {
            val intent = Intent(context, TransferActionReceiver::class.java)
                .setAction(action)
                .putExtra(EXTRA_ID, id.toString())
            return PendingIntent.getBroadcast(
                context, (action + id).hashCode(), intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }
    }
}
