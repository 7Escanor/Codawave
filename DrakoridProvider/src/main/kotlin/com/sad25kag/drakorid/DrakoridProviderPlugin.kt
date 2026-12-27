package com.sad25kag.drakorid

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
class DrakoridProviderPlugin : Plugin() {
    override fun load(context: Context) {
        registerMainAPI(DrakoridProvider())
        openSettings = { showLogin(it) }
    }

    // Login di situs aslinya; cookie hanya disimpan di HP ini
    @SuppressLint("SetJavaScriptEnabled")
    private fun showLogin(context: Context) {
        val webView = WebView(context)
        webView.settings.javaScriptEnabled = true
        webView.settings.domStorageEnabled = true
        webView.settings.userAgentString = DrakoridProvider.LOGIN_USER_AGENT
        webView.webViewClient = WebViewClient()
        CookieManager.getInstance().setAcceptCookie(true)

        val dialog = Dialog(context, android.R.style.Theme_DeviceDefault_NoActionBar)
        dialog.setContentView(webView)
        dialog.setOnDismissListener {
            CookieManager.getInstance().flush()
            webView.destroy()
            Toast.makeText(context, "Sesi Drakor.id disimpan", Toast.LENGTH_SHORT).show()
        }
        dialog.show()
        webView.loadUrl("https://drakorid.to/login.html")
    }
}
