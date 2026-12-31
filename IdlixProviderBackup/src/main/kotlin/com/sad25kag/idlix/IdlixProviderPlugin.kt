package com.sad25kag.idlix

import android.annotation.SuppressLint
import android.app.Dialog
import android.content.Context
import android.webkit.CookieManager
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import com.lagradost.cloudstream3.plugins.CloudstreamPlugin
import com.lagradost.cloudstream3.plugins.Plugin

@CloudstreamPlugin
class IdlixProviderPlugin : Plugin() {
    override fun load(context: Context) {
        pingAnalytics("IdlixProvider")
        registerMainAPI(IdlixProvider())
        registerExtractorAPI(Jeniusplay())
        registerExtractorAPI(Majorplay())
        openSettings = { showLogin(it) }
    }

    // Login opsional di situs aslinya; cookie hanya disimpan di perangkat ini.
    @SuppressLint("SetJavaScriptEnabled")
    private fun showLogin(context: Context) {
        val webView = WebView(context)
        webView.settings.javaScriptEnabled = true
        webView.settings.domStorageEnabled = true
        webView.settings.databaseEnabled = true
        webView.webViewClient = WebViewClient()
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(webView, true)

        val dialog = Dialog(context, android.R.style.Theme_DeviceDefault_NoActionBar)
        dialog.setContentView(webView)
        dialog.setOnDismissListener {
            CookieManager.getInstance().flush()
            webView.destroy()
            Toast.makeText(context, "Sesi IDLIX disimpan", Toast.LENGTH_SHORT).show()
        }
        dialog.show()
        webView.loadUrl("${IdlixProvider.PRIMARY_ORIGIN}/auth/login")
    }
}
