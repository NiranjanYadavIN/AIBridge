package com.example.browser

import android.graphics.Bitmap
import android.net.http.SslError
import android.webkit.RenderProcessGoneDetail
import android.webkit.SslErrorHandler
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.webkit.WebViewAssetLoader
import java.io.ByteArrayInputStream

/**
 * Hardened WebViewClient enforcing the local-only allowlist via WebViewAssetLoader
 * with fail-closed 403 responses for any unmatched paths or external origins.
 */
class RevaWebViewClient(
  private val assetLoader: WebViewAssetLoader? = null,
  private val isAllowedNavigationUrl: (String?) -> Boolean = UrlAllowlist::isAllowedNavigation,
  private val isAllowedResourceUrl: (String?) -> Boolean = UrlAllowlist::isAllowedResource,
  private val onPageLoadStarted: (view: WebView?, url: String?) -> Unit,
  private val onPageLoadFinished: (view: WebView?, url: String?) -> Unit,
  private val onMainFrameLoadError: (view: WebView?, description: String) -> Unit,
  private val onBlockedNavigation: (view: WebView?, blockedUrl: String?) -> Unit,
  private val onRendererFailure: (view: WebView?) -> Unit,
) : WebViewClient() {

  override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
    val targetUrl = request?.url?.toString()
    if (request?.isForMainFrame != false && isAllowedNavigationUrl(targetUrl)) {
      return false
    }
    onBlockedNavigation(view, targetUrl)
    return true
  }

  @Deprecated("Deprecated in Java")
  override fun shouldOverrideUrlLoading(view: WebView?, url: String?): Boolean {
    if (isAllowedNavigationUrl(url)) {
      return false
    }
    onBlockedNavigation(view, url)
    return true
  }

  override fun shouldInterceptRequest(
    view: WebView?,
    request: WebResourceRequest?,
  ): WebResourceResponse? {
    val uri = request?.url
    val targetUrl = uri?.toString()
    if (uri != null && isAllowedResourceUrl(targetUrl)) {
      val intercepted = assetLoader?.shouldInterceptRequest(uri)
      if (intercepted != null) {
        return intercepted
      }
    }
    return forbiddenResponse()
  }

  override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
    super.onPageStarted(view, url, favicon)
    if (!isAllowedNavigationUrl(url)) {
      view?.stopLoading()
      onBlockedNavigation(view, url)
      return
    }
    onPageLoadStarted(view, url)
  }

  override fun onPageFinished(view: WebView?, url: String?) {
    super.onPageFinished(view, url)
    val currentViewUrl = view?.url
    if (
      !isAllowedNavigationUrl(url) ||
        (currentViewUrl != null && !isAllowedNavigationUrl(currentViewUrl))
    ) {
      onBlockedNavigation(view, url ?: currentViewUrl)
      return
    }
    onPageLoadFinished(view, url)
  }

  override fun onReceivedError(
    view: WebView?,
    request: WebResourceRequest?,
    error: WebResourceError?,
  ) {
    super.onReceivedError(view, request, error)
    if (request?.isForMainFrame == true) {
      val detail = error?.description?.toString()?.takeIf { it.isNotBlank() }
        ?: "Failed to load local asset."
      onMainFrameLoadError(view, detail)
    }
  }

  override fun onReceivedHttpError(
    view: WebView?,
    request: WebResourceRequest?,
    errorResponse: WebResourceResponse?,
  ) {
    super.onReceivedHttpError(view, request, errorResponse)
    if (request?.isForMainFrame == true) {
      onMainFrameLoadError(view, "Unexpected HTTP error loading local asset.")
    }
  }

  override fun onReceivedSslError(
    view: WebView?,
    handler: SslErrorHandler?,
    error: SslError?,
  ) {
    handler?.cancel()
    onMainFrameLoadError(view, "SSL/TLS connection is not permitted for local view.")
  }

  override fun onRenderProcessGone(
    view: WebView?,
    detail: RenderProcessGoneDetail?,
  ): Boolean {
    onRendererFailure(view)
    return true
  }

  private fun forbiddenResponse(): WebResourceResponse =
    WebResourceResponse(
      "text/plain",
      "utf-8",
      403,
      "Forbidden",
      emptyMap(),
      ByteArrayInputStream(ByteArray(0)),
    )
}
