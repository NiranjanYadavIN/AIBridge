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
 * Strictly pinned WebViewClient for the connected-only read-only public demo.
 * Allows only main-document HTTPS navigation to https://example.com/ and blocks
 * all redirects, third-party subresources, frames, and TLS errors.
 */
class PublicDemoWebViewClient(
  private val onPageLoadStarted: (view: WebView?, url: String?) -> Unit,
  private val onPageLoadFinished: (view: WebView?, url: String?) -> Unit,
  private val onMainFrameLoadError: (view: WebView?, description: String) -> Unit,
  private val onBlockedNavigation: (view: WebView?, blockedUrl: String?) -> Unit,
  private val onRendererFailure: (view: WebView?) -> Unit,
) : WebViewClient() {

  override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
    val targetUrl = request?.url?.toString()
    if (request?.isForMainFrame == true && UrlAllowlist.isAllowedPublicDemoNavigation(targetUrl)) {
      return false
    }
    onBlockedNavigation(view, targetUrl)
    return true
  }

  @Deprecated("Deprecated in Java")
  override fun shouldOverrideUrlLoading(view: WebView?, url: String?): Boolean {
    if (UrlAllowlist.isAllowedPublicDemoNavigation(url)) {
      return false
    }
    onBlockedNavigation(view, url)
    return true
  }

  override fun shouldInterceptRequest(
    view: WebView?,
    request: WebResourceRequest?,
  ): WebResourceResponse? {
    val targetUrl = request?.url?.toString()
    if (request?.isForMainFrame == true && UrlAllowlist.isAllowedPublicDemoNavigation(targetUrl)) {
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
    if (!UrlAllowlist.isAllowedPublicDemoNavigation(url)) {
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
      !UrlAllowlist.isAllowedPublicDemoNavigation(url) ||
        (currentViewUrl != null && !UrlAllowlist.isAllowedPublicDemoNavigation(currentViewUrl))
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
        ?: "Public demo page could not be reached."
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
      val code = errorResponse?.statusCode ?: 0
      onMainFrameLoadError(view, "Public demo returned HTTP $code.")
    }
  }

  override fun onReceivedSslError(
    view: WebView?,
    handler: SslErrorHandler?,
    error: SslError?,
  ) {
    handler?.cancel()
    onMainFrameLoadError(view, "TLS certificate verification failed for public demo.")
  }

  override fun onRenderProcessGone(
    view: WebView?,
    detail: RenderProcessGoneDetail?,
  ): Boolean {
    onRendererFailure(view)
    return true
  }
}
