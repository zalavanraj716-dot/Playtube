package com.example.playtube

import android.content.Context
import android.webkit.CookieManager
import java.io.File

object PtYtCookieExport {
    fun exportNetscapeCookies(ctx: Context): File? {
        return try {
            val raw = CookieManager.getInstance().getCookie("https://www.youtube.com")
                ?: CookieManager.getInstance().getCookie("https://m.youtube.com")
                ?: return null
            if (raw.isBlank()) return null
            val sb = StringBuilder("# Netscape HTTP Cookie File\n")
            val exp = (System.currentTimeMillis() / 1000L) + 86400L * 30L
            var count = 0
            for (part in raw.split(";")) {
                val kv = part.trim()
                val eq = kv.indexOf('=')
                if (eq <= 0) continue
                val k = kv.substring(0, eq).trim()
                val v = kv.substring(eq + 1).trim()
                if (k.isBlank()) continue
                sb.append(".youtube.com\tTRUE\t/\tTRUE\t").append(exp).append("\t").append(k).append("\t").append(v).append("\n")
                count++
            }
            if (count == 0) return null
            val out = File(ctx.cacheDir, "pt_yt_cookies.txt")
            out.writeText(sb.toString())
            out
        } catch (_: Throwable) {
            null
        }
    }
}
