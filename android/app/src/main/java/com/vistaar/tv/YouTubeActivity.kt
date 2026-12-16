package com.vistaar.tv

import android.app.Activity
import android.graphics.Color
import android.os.Bundle
import android.view.View
import android.webkit.PermissionRequest
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout

/** Official YouTube site in an isolated view with no application JavaScript bridge. */
class YouTubeActivity : Activity() {
    private lateinit var root: FrameLayout
    private lateinit var web: WebView
    private var full: View? = null
    private var fullscreenCallback: WebChromeClient.CustomViewCallback? = null
    private fun allowed(request: WebResourceRequest) = request.url.scheme == "https" && request.url.host in setOf("www.youtube.com", "m.youtube.com", "consent.youtube.com")
    @Suppress("SetJavaScriptEnabled", "DEPRECATION")
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        web = WebView(this).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            settings.mixedContentMode = android.webkit.WebSettings.MIXED_CONTENT_NEVER_ALLOW
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = request.isForMainFrame && !allowed(request)
                override fun shouldOverrideUrlLoading(view: WebView, url: String): Boolean {
                    val uri = android.net.Uri.parse(url)
                    return uri.scheme != "https" || uri.host !in setOf("www.youtube.com", "m.youtube.com", "consent.youtube.com")
                }
            }
            webChromeClient = object : WebChromeClient() {
                override fun onPermissionRequest(request: PermissionRequest) = request.deny()
                override fun onShowCustomView(view: View, callback: CustomViewCallback) {
                    if (full != null) { callback.onCustomViewHidden(); return }
                    full = view; fullscreenCallback = callback
                    root.addView(view, FrameLayout.LayoutParams(-1, -1)); web.visibility = View.GONE
                    window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                }
                override fun onHideCustomView() { exitVideoFullscreen() }
            }
        }
        root.addView(web, FrameLayout.LayoutParams(-1, -1)); setContentView(root)
        web.loadUrl("https://m.youtube.com/")
    }
    @Suppress("DEPRECATION")
    private fun exitVideoFullscreen() {
        val view = full ?: return
        root.removeView(view); full = null; web.visibility = View.VISIBLE; window.decorView.systemUiVisibility = 0
        fullscreenCallback?.onCustomViewHidden(); fullscreenCallback = null
    }
    @Deprecated("Deprecated in Java")
    override fun onBackPressed() { if (full != null) exitVideoFullscreen() else if (web.canGoBack()) web.goBack() else super.onBackPressed() }
    override fun onPause() { web.onPause(); super.onPause() }
    override fun onResume() { super.onResume(); web.onResume() }
    override fun onDestroy() { exitVideoFullscreen(); root.removeView(web); web.destroy(); super.onDestroy() }
}
