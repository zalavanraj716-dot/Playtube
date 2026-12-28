package com.example.playtube

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class DownloadActionReceiver : BroadcastReceiver() {
    companion object {
        const val ACTION_PAUSE = "com.example.playtube.ACTION_DL_PAUSE"
        const val ACTION_RESUME = "com.example.playtube.ACTION_DL_RESUME"
        const val ACTION_CANCEL = "com.example.playtube.ACTION_DL_CANCEL"
        const val EXTRA_JOB_ID = "dl_job_id"
    }

    override fun onReceive(context: Context, intent: Intent?) {
        val jobId = intent?.getIntExtra(EXTRA_JOB_ID, -1) ?: -1
        if (jobId < 0) return
        when (intent?.action) {
            ACTION_PAUSE -> MediaDownloadManager.pauseDownload(jobId)
            ACTION_CANCEL -> {
                MediaDownloadManager.cancelDownload(jobId)
                try {
                    (context.getSystemService(Context.NOTIFICATION_SERVICE) as? android.app.NotificationManager)?.cancel(jobId)
                } catch (_: Throwable) {}
            }
            ACTION_RESUME -> {
                val st = DownloadProgressBus.getRecentDownloads().firstOrNull { it.jobId == jobId }
                    ?: DownloadProgressBus.getActiveDownloads().firstOrNull { it.jobId == jobId }
                if (st != null && st.jobSpec != null) {
                    MediaDownloadManager.resumeOrRetryDownload(context.applicationContext, st)
                }
            }
        }
    }
}
