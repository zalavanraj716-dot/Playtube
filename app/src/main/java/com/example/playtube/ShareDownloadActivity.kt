package com.example.playtube

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.view.WindowManager
import android.widget.Toast

// Transparent Floating Popup Activity: stays right on top of Instagram / YouTube / Chrome when sharing a link!
class ShareDownloadActivity : Activity() {
    private var activeDialog: android.app.Dialog? = null
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        window.setDimAmount(0.45f)

        YtDlpEngine.warmup(this)
        handleShareIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleShareIntent(intent)
    }

    private fun handleShareIntent(intent: Intent?) {
        val raw = intent?.getStringExtra(Intent.EXTRA_TEXT)
            ?: intent?.getStringExtra(Intent.EXTRA_SUBJECT)
            ?: intent?.dataString
            ?: ""
        val url = YoutubeStreamExtractor.extractFirstUrl(raw)
        if (!url.startsWith("http://") && !url.startsWith("https://")) {
            Toast.makeText(this, "No downloadable link found", Toast.LENGTH_SHORT).show()
            finishCleanly()
            return
        }
        val subject = intent?.getStringExtra(Intent.EXTRA_SUBJECT).orEmpty().takeIf { !it.startsWith("http") }.orEmpty()

        try { activeDialog?.setOnDismissListener(null); activeDialog?.dismiss() } catch (_: Throwable) {}
        activeDialog = DownloadSheet.showForUrl(
            ctx = this,
            rawUrl = url,
            hintTitle = subject,
            onPlayInApp = { ytUrl ->
                try {
                    val playIntent = Intent(this, MainActivity::class.java).apply {
                        action = Intent.ACTION_VIEW
                        data = android.net.Uri.parse(ytUrl)
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                    }
                    startActivity(playIntent)
                } catch (_: Throwable) {}
                finishCleanly()
            },
            onDismiss = { finishCleanly() }
        )
    }

    @Suppress("DEPRECATION")
    private fun finishCleanly() {
        if (!isFinishing) {
            finish()
            overridePendingTransition(0, 0)
        }
    }
}
