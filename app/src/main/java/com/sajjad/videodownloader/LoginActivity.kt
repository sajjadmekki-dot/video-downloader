package com.sajjad.videodownloader

import android.annotation.SuppressLint
import android.content.Context
import android.os.Bundle
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.LinearLayout
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.button.MaterialButton
import java.io.File

/**
 * تسجيل دخول لانستغرام/فيسبوك داخل التطبيق.
 * بعد الدخول نحفظ الكوكيز بملف يستخدمه yt-dlp، لأن انستغرام صار يطلب تسجيل دخول للتنزيل.
 */
class LoginActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_SITE = "site"
        private val DOMAINS = listOf(
            "instagram.com", "facebook.com", "tiktok.com", "x.com", "twitter.com", "youtube.com"
        )

        fun cookiesFile(ctx: Context) = File(ctx.filesDir, "cookies.txt")

        /** يكتب كل الكوكيز المحفوظة بصيغة Netscape اللي يفهمها yt-dlp */
        fun exportCookies(ctx: Context): Int {
            val cm = CookieManager.getInstance()
            cm.flush()
            val expiry = System.currentTimeMillis() / 1000 + 365L * 24 * 3600
            val sb = StringBuilder("# Netscape HTTP Cookie File\n")
            var count = 0
            for (domain in DOMAINS) {
                val raw = cm.getCookie("https://www.$domain") ?: continue
                raw.split(";").map { it.trim() }.filter { it.contains("=") }.forEach { pair ->
                    val name = pair.substringBefore("=")
                    val value = pair.substringAfter("=")
                    sb.append(".$domain\tTRUE\t/\tTRUE\t$expiry\t$name\t$value\n")
                    count++
                }
            }
            if (count > 0) cookiesFile(ctx).writeText(sb.toString())
            return count
        }

        fun logout(ctx: Context) {
            CookieManager.getInstance().removeAllCookies(null)
            CookieManager.getInstance().flush()
            cookiesFile(ctx).delete()
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val site = intent.getStringExtra(EXTRA_SITE) ?: "https://www.instagram.com/accounts/login/"

        val web = WebView(this).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            webViewClient = WebViewClient()
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, true)

        val done = MaterialButton(this).apply {
            text = "✅  خلصت تسجيل الدخول"
            setOnClickListener {
                val n = exportCookies(this@LoginActivity)
                Toast.makeText(
                    this@LoginActivity,
                    if (n > 0) "تم حفظ تسجيل الدخول" else "ما تم تسجيل دخول",
                    Toast.LENGTH_SHORT
                ).show()
                finish()
            }
        }

        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(web)
            addView(done, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 160))
        })

        web.loadUrl(site)
    }
}
