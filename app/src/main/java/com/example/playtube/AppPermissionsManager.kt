package com.example.playtube

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.view.Gravity
import android.view.ViewGroup
import android.view.Window
import android.view.animation.DecelerateInterpolator
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat

object AppPermissionsManager {
    const val REQ_STARTUP_PERMS = 1091
    const val REQ_AUDIO_PERM = 1092
    const val REQ_DOWNLOAD_PERMS = 1093

    private const val PREF = "playtube_perm_prefs_v1"
    private const val KEY_STARTUP_ASKED = "startup_perms_asked"
    private const val KEY_BATTERY_ASKED = "battery_opt_asked"

    private var sessionDownloadAsked = false
    private var sessionAudioAsked = false

    fun hasNotificationPermission(ctx: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
        return ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
    }

    fun hasAudioPermission(ctx: Context): Boolean {
        val perm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_AUDIO
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }
        return ContextCompat.checkSelfPermission(ctx, perm) == PackageManager.PERMISSION_GRANTED
    }

    fun hasDownloadPermissions(ctx: Context): Boolean {
        val notifOk = hasNotificationPermission(ctx)
        val storageOk = when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU ->
                ContextCompat.checkSelfPermission(ctx, Manifest.permission.READ_MEDIA_VIDEO) == PackageManager.PERMISSION_GRANTED &&
                    ContextCompat.checkSelfPermission(ctx, Manifest.permission.READ_MEDIA_AUDIO) == PackageManager.PERMISSION_GRANTED
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q ->
                ContextCompat.checkSelfPermission(ctx, Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
            else ->
                ContextCompat.checkSelfPermission(ctx, Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED &&
                    ContextCompat.checkSelfPermission(ctx, Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
        }
        return notifOk && storageOk
    }

    fun isBatteryUnrestricted(ctx: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return true
        return try {
            val pm = ctx.getSystemService(Context.POWER_SERVICE) as PowerManager
            pm.isIgnoringBatteryOptimizations(ctx.packageName)
        } catch (_: Throwable) {
            true
        }
    }

    private fun collectMissingRuntimePermissions(ctx: Context): Array<String> {
        val list = mutableListOf<String>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            list.add(Manifest.permission.POST_NOTIFICATIONS)
            list.add(Manifest.permission.READ_MEDIA_AUDIO)
            list.add(Manifest.permission.READ_MEDIA_VIDEO)
        } else {
            list.add(Manifest.permission.READ_EXTERNAL_STORAGE)
            if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.P) {
                list.add(Manifest.permission.WRITE_EXTERNAL_STORAGE)
            }
        }
        return list.filter {
            ContextCompat.checkSelfPermission(ctx, it) != PackageManager.PERMISSION_GRANTED
        }.toTypedArray()
    }

    fun allCorePermissionsGranted(ctx: Context): Boolean =
        collectMissingRuntimePermissions(ctx).isEmpty()

    fun requestAllOnStartup(activity: Activity) {
        val sp = activity.getSharedPreferences(PREF, Context.MODE_PRIVATE)
        val alreadyAsked = sp.getBoolean(KEY_STARTUP_ASKED, false)
        val missing = collectMissingRuntimePermissions(activity)
        if (!alreadyAsked) {
            sp.edit().putBoolean(KEY_STARTUP_ASKED, true).apply()
            if (missing.isNotEmpty()) {
                try {
                    ActivityCompat.requestPermissions(activity, missing, REQ_STARTUP_PERMS)
                } catch (_: Throwable) {}
                return
            }
        }
        // If runtime permissions were already granted (or asked before), gently offer battery optimization once
        maybePromptBatteryOnce(activity)
    }

    fun requestMissingRuntimePermissions(activity: Activity, reqCode: Int = REQ_STARTUP_PERMS): Boolean {
        val missing = collectMissingRuntimePermissions(activity)
        if (missing.isEmpty()) return false
        try {
            ActivityCompat.requestPermissions(activity, missing, reqCode)
        } catch (_: Throwable) {}
        return true
    }

    fun requestAudioOnDemand(activity: Activity) {
        if (hasAudioPermission(activity)) return
        val perm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_AUDIO
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }
        if (sessionAudioAsked && !ActivityCompat.shouldShowRequestPermissionRationale(activity, perm)) {
            showFeaturePermissionDialog(
                ctx = activity,
                title = "Music Library Permission",
                message = "Allow Audio access to scan and play your phone's local songs. You can still use Home Feed and Video Player without it.",
                actionLabel = "Open App Settings"
            ) { openAppPermissionSettings(activity) }
            return
        }
        sessionAudioAsked = true
        try {
            ActivityCompat.requestPermissions(activity, arrayOf(perm), REQ_AUDIO_PERM)
        } catch (_: Throwable) {}
    }

    fun requestDownloadOnDemand(activity: Activity) {
        if (hasDownloadPermissions(activity) || sessionDownloadAsked) return
        sessionDownloadAsked = true
        val missing = mutableListOf<String>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (!hasNotificationPermission(activity)) missing.add(Manifest.permission.POST_NOTIFICATIONS)
            if (ContextCompat.checkSelfPermission(activity, Manifest.permission.READ_MEDIA_VIDEO) != PackageManager.PERMISSION_GRANTED) {
                missing.add(Manifest.permission.READ_MEDIA_VIDEO)
            }
            if (ContextCompat.checkSelfPermission(activity, Manifest.permission.READ_MEDIA_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                missing.add(Manifest.permission.READ_MEDIA_AUDIO)
            }
        } else {
            if (ContextCompat.checkSelfPermission(activity, Manifest.permission.READ_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
                missing.add(Manifest.permission.READ_EXTERNAL_STORAGE)
            }
            if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.P &&
                ContextCompat.checkSelfPermission(activity, Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED
            ) {
                missing.add(Manifest.permission.WRITE_EXTERNAL_STORAGE)
            }
        }
        if (missing.isNotEmpty()) {
            try {
                ActivityCompat.requestPermissions(activity, missing.toTypedArray(), REQ_DOWNLOAD_PERMS)
            } catch (_: Throwable) {}
        }
    }

    fun maybePromptBatteryOnce(activity: Activity) {
        if (isBatteryUnrestricted(activity)) return
        val sp = activity.getSharedPreferences(PREF, Context.MODE_PRIVATE)
        if (sp.getBoolean(KEY_BATTERY_ASKED, false)) return
        sp.edit().putBoolean(KEY_BATTERY_ASKED, true).apply()
        activity.window?.decorView?.postDelayed({
            if (!activity.isFinishing && !activity.isDestroyed && !isBatteryUnrestricted(activity)) {
                showBatteryOptimizationDialog(activity)
            }
        }, 700L)
    }

    @SuppressLint("BatteryLife")
    fun requestBatteryUnrestrictedDirect(ctx: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return
        if (isBatteryUnrestricted(ctx)) {
            Toast.makeText(ctx, "Background battery is already Unrestricted ✓", Toast.LENGTH_SHORT).show()
            return
        }
        try {
            val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                data = Uri.parse("package:${ctx.packageName}")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            ctx.startActivity(intent)
        } catch (_: Throwable) {
            try {
                ctx.startActivity(
                    Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            } catch (_: Throwable) {
                openAppPermissionSettings(ctx)
            }
        }
    }

    fun openAppPermissionSettings(ctx: Context) {
        try {
            ctx.startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                    data = Uri.parse("package:${ctx.packageName}")
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            )
        } catch (_: Throwable) {}
    }

    fun showBatteryOptimizationDialog(ctx: Context, onDismiss: () -> Unit = {}) {
        showFeaturePermissionDialog(
            ctx = ctx,
            title = "Keep Playing in Background",
            message = "Allow Unrestricted Battery for PlayTube so background music, screen-off playback and downloads never stop or crash.",
            actionLabel = "Allow Unrestricted",
            onDismiss = onDismiss
        ) {
            requestBatteryUnrestrictedDirect(ctx)
        }
    }

    private fun showFeaturePermissionDialog(
        ctx: Context,
        title: String,
        message: String,
        actionLabel: String,
        onDismiss: () -> Unit = {},
        onAllow: () -> Unit
    ) {
        val p = AppTheme.of(ctx)
        fun dp(v: Int) = AppTheme.dp(ctx, v)
        val dlg = Dialog(ctx)
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE)

        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(12), dp(18), dp(18))
            background = NeumorphStyle.raised(dp(26).toFloat(), p.isDark)
        }
        root.addView(NeumorphStyle.makePopupHandle(ctx))
        root.addView(TextView(ctx).apply {
            text = title
            textSize = 17f; setTypeface(null, Typeface.BOLD); setTextColor(p.textPrimary)
        })
        root.addView(TextView(ctx).apply {
            text = message
            textSize = 13f; setTextColor(p.textSecondary)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(6); bottomMargin = dp(16)
            }
        })
        val row = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val btnLater = TextView(ctx).apply {
            text = "Not Now"; textSize = 13f; setTypeface(null, Typeface.BOLD); setTextColor(p.textPrimary)
            gravity = Gravity.CENTER; minimumHeight = dp(44)
            setPadding(dp(14), dp(11), dp(14), dp(11))
            background = NeumorphStyle.raised(dp(16).toFloat(), p.isDark)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 0.85f).apply { marginEnd = dp(10) }
            AppTheme.attachBounce(this)
            setOnClickListener { dlg.dismiss() }
        }
        val btnAllow = TextView(ctx).apply {
            text = actionLabel; textSize = 13f; setTypeface(null, Typeface.BOLD); setTextColor(Color.WHITE)
            gravity = Gravity.CENTER; minimumHeight = dp(44)
            setPadding(dp(14), dp(11), dp(14), dp(11))
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(Color.parseColor("#5B63F6"), Color.parseColor("#8B5CF6"))
            ).apply { cornerRadius = dp(16).toFloat() }
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.3f)
            AppTheme.attachBounce(this)
            setOnClickListener { dlg.dismiss(); onAllow() }
        }
        row.addView(btnLater); row.addView(btnAllow)
        root.addView(row)
        root.translationY = dp(32).toFloat(); root.alpha = 0f
        dlg.setContentView(root)
        UiIcons.applyDialogPosition(ctx, dlg.window)
        dlg.setOnDismissListener { onDismiss() }
        dlg.show()
        root.animate().translationY(0f).alpha(1f).setDuration(200L).setInterpolator(DecelerateInterpolator(2.0f)).start()
    }
}
