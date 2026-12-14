package com.example.browser

import android.annotation.SuppressLint
import android.os.Build
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView

/**
 * Configures an isolated WebView instance for offline bundled asset execution
 * and manages safe page loading, JS evaluation, and teardown.
 */
object IsolatedWebViewConfigurator {

  @SuppressLint("SetJavaScriptEnabled")
  @Suppress("DEPRECATION")
  fun configure(webView: WebView, client: RevaWebViewClient) {
    webView.webViewClient = client
    webView.webChromeClient = object : WebChromeClient() {
      override fun onCreateWindow(
        view: WebView?,
        isDialog: Boolean,
        isUserGesture: Boolean,
        resultMsg: android.os.Message?,
      ): Boolean = false
    }

    webView.settings.apply {
      javaScriptEnabled = true
      allowFileAccess = false
      allowContentAccess = false
      allowFileAccessFromFileURLs = false
      allowUniversalAccessFromFileURLs = false
      blockNetworkLoads = true
      blockNetworkImage = true
      setSupportMultipleWindows(false)
      javaScriptCanOpenWindowsAutomatically = false
      domStorageEnabled = false
      databaseEnabled = false
      cacheMode = WebSettings.LOAD_NO_CACHE
      setGeolocationEnabled(false)
      mediaPlaybackRequiresUserGesture = true
      mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
      saveFormData = false
      setSupportZoom(false)
      builtInZoomControls = false
      displayZoomControls = false
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        safeBrowsingEnabled = true
      }
    }
  }

  fun destroy(webView: WebView) {
    webView.stopLoading()
    webView.webChromeClient = null
    webView.webViewClient = WebViewClientStub
    webView.removeAllViews()
    webView.destroy()
  }

  private object WebViewClientStub : android.webkit.WebViewClient()
}
