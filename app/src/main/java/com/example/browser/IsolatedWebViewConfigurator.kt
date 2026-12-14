package com.example.browser

import android.annotation.SuppressLint
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Message
import android.view.View
import android.webkit.CookieManager
import android.webkit.GeolocationPermissions
import android.webkit.JsPromptResult
import android.webkit.JsResult
import android.webkit.PermissionRequest
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.webkit.WebViewAssetLoader

/**
 * Configures hardened, isolated WebView instances for bundled local assets
 * and for the connected-only read-only public demo, plus safe lifecycle teardown.
 */
object IsolatedWebViewConfigurator {

  fun createLocalAssetLoader(context: Context): WebViewAssetLoader {
    return WebViewAssetLoader.Builder()
      .setDomain(UrlAllowlist.APP_ASSETS_HOST)
      .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(context.applicationContext))
      .build()
  }

  fun setWebDebuggingEnabled(enabled: Boolean) {
    runCatching { WebView.setWebContentsDebuggingEnabled(enabled) }
  }

  @SuppressLint("SetJavaScriptEnabled")
  fun configure(
    webView: WebView,
    client: WebViewClient,
    webDebuggingEnabled: Boolean = false,
  ) {
    configureCommon(
      webView = webView,
      client = client,
      blockNetworkLoads = true,
      webDebuggingEnabled = webDebuggingEnabled,
    )
  }

  @SuppressLint("SetJavaScriptEnabled")
  fun configurePublicDemo(
    webView: WebView,
    client: WebViewClient,
    webDebuggingEnabled: Boolean = false,
  ) {
    configureCommon(
      webView = webView,
      client = client,
      blockNetworkLoads = false,
      webDebuggingEnabled = webDebuggingEnabled,
    )
  }

  @SuppressLint("SetJavaScriptEnabled")
  @Suppress("DEPRECATION")
  private fun configureCommon(
    webView: WebView,
    client: WebViewClient,
    blockNetworkLoads: Boolean,
    webDebuggingEnabled: Boolean,
  ) {
    setWebDebuggingEnabled(webDebuggingEnabled)
    webView.webViewClient = client
    webView.webChromeClient = HardenedWebChromeClient()
    webView.setDownloadListener { _, _, _, _, _ -> /* Downloads disabled */ }
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
      webView.importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
    }

    runCatching {
      val cookieManager = CookieManager.getInstance()
      cookieManager.setAcceptCookie(false)
      cookieManager.setAcceptThirdPartyCookies(webView, false)
    }

    webView.settings.apply {
      javaScriptEnabled = true
      allowFileAccess = false
      allowContentAccess = false
      allowFileAccessFromFileURLs = false
      allowUniversalAccessFromFileURLs = false
      this.blockNetworkLoads = blockNetworkLoads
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
    runCatching {
      webView.stopLoading()
      webView.loadUrl("about:blank")
      webView.clearHistory()
      webView.webChromeClient = null
      webView.webViewClient = WebViewClientStub
      webView.removeAllViews()
      webView.destroy()
    }
  }

  private class HardenedWebChromeClient : WebChromeClient() {
    override fun onCreateWindow(
      view: WebView?,
      isDialog: Boolean,
      isUserGesture: Boolean,
      resultMsg: Message?,
    ): Boolean = false

    override fun onJsAlert(
      view: WebView?,
      url: String?,
      message: String?,
      result: JsResult?,
    ): Boolean {
      result?.cancel()
      return true
    }

    override fun onJsConfirm(
      view: WebView?,
      url: String?,
      message: String?,
      result: JsResult?,
    ): Boolean {
      result?.cancel()
      return true
    }

    override fun onJsPrompt(
      view: WebView?,
      url: String?,
      message: String?,
      defaultValue: String?,
      result: JsPromptResult?,
    ): Boolean {
      result?.cancel()
      return true
    }

    override fun onGeolocationPermissionsShowPrompt(
      origin: String?,
      callback: GeolocationPermissions.Callback?,
    ) {
      callback?.invoke(origin, false, false)
    }

    override fun onPermissionRequest(request: PermissionRequest?) {
      request?.deny()
    }

    override fun onShowFileChooser(
      webView: WebView?,
      filePathCallback: ValueCallback<Array<Uri>>?,
      fileChooserParams: FileChooserParams?,
    ): Boolean {
      filePathCallback?.onReceiveValue(null)
      return false
    }
  }

  private object WebViewClientStub : WebViewClient()
}
