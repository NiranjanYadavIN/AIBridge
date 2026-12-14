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
import java.io.ByteArrayInputStream

/**
 * Hardened WebViewClient enforcing the local-only allowlist and reporting page load,
 * navigation-block, and renderer events back to the controller.
 */
class RevaWebViewClient(
  private val onPageLoadStarted: (url: String?) -> Unit,
  private val onPageLoadFinished: (view: WebView?, url: String?) -> Unit,
  private val onMainFrameLoadError: (description: String) -> Unit,
  private val onBlockedNavigation: (blockedUrl: String?) -> Unit,
  private val onRendererFailure: () -> Unit,
) : WebViewClient() {

  override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
    val targetUrl = request?.url?.toString()
    if (UrlAllowlist.isAllowedNavigation(targetUrl)) {
      return false
    }
    onBlockedNavigation(targetUrl)
    return true
  }

  @Deprecated("Deprecated in Java")
  override fun shouldOverrideUrlLoading(view: WebView?, url: String?): Boolean {
    if (UrlAllowlist.isAllowedNavigation(url)) {
      return false
    }
    onBlockedNavigation(url)
    return true
  }

  override fun shouldInterceptRequest(
    view: WebView?,
    request: WebResourceRequest?,
  ): WebResourceResponse? {
    val targetUrl = request?.url?.toString()
    if (UrlAllowlist.isAllowedResource(targetUrl)) {
      return null
    }
    return WebResourceResponse(
      "text/plain",
      "utf-8",
      403,
      "Forbidden",
      emptyMap(),
      ByteArrayInputStream(ByteArray(0)),
    )
  }

  override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
    super.onPageStarted(view, url, favicon)
    if (!UrlAllowlist.isAllowedNavigation(url)) {
      view?.stopLoading()
      onBlockedNavigation(url)
      return
    }
    onPageLoadStarted(url)
  }

  override fun onPageFinished(view: WebView?, url: String?) {
    super.onPageFinished(view, url)
    val currentViewUrl = view?.url
    if (
      !UrlAllowlist.isAllowedNavigation(url) ||
        (currentViewUrl != null && !UrlAllowlist.isAllowedNavigation(currentViewUrl))
    ) {
      onBlockedNavigation(url ?: currentViewUrl)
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
        ?: "Failed to load local test page."
      onMainFrameLoadError(detail)
    }
  }

  override fun onReceivedHttpError(
    view: WebView?,
    request: WebResourceRequest?,
    errorResponse: WebResourceResponse?,
  ) {
    super.onReceivedHttpError(view, request, errorResponse)
    if (request?.isForMainFrame == true) {
      onMainFrameLoadError("Unexpected HTTP error loading local asset.")
    }
  }

  override fun onReceivedSslError(
    view: WebView?,
    handler: SslErrorHandler?,
    error: SslError?,
  ) {
    handler?.cancel()
    onMainFrameLoadError("SSL/TLS connection is not permitted.")
  }

  override fun onRenderProcessGone(
    view: WebView?,
    detail: RenderProcessGoneDetail?,
  ): Boolean {
    onRendererFailure()
    return true
  }
}
