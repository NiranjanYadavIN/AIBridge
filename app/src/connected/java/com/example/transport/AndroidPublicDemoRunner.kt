package com.example.transport

import android.content.Context
import android.webkit.WebView
import com.example.browser.DomExtractionParser
import com.example.browser.IsolatedWebViewConfigurator
import com.example.browser.PublicDemoWebViewClient
import com.example.browser.StructuredDomResult
import com.example.browser.UrlAllowlist
import com.example.engine.PublicDemoRunner
import com.example.engine.WebExecutionOutcome
import com.example.protocol.ErrorCode
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

/**
 * Connected-only read-only public demo runner using a separate short-lived WebView
 * strictly pinned to https://example.com/. Destroys the WebView immediately after read.
 */
class AndroidPublicDemoRunner(
  private val appContext: Context,
) : PublicDemoRunner {

  override suspend fun fetchFixedPublicDemo(timeoutMs: Long): WebExecutionOutcome {
    var shortLivedWebView: WebView? = null
    return try {
      withTimeout(timeoutMs) {
        val loadDeferred = CompletableDeferred<WebExecutionOutcome?>()
        val webView = withContext(Dispatchers.Main.immediate) {
          val wv = WebView(appContext.applicationContext)
          shortLivedWebView = wv
          val client = PublicDemoWebViewClient(
            onPageLoadStarted = { _, url ->
              if (!UrlAllowlist.isAllowedPublicDemoNavigation(url)) {
                loadDeferred.complete(
                  WebExecutionOutcome.Failed(ErrorCode.BLOCKED_NAVIGATION, "Blocked unexpected public origin.")
                )
              }
            },
            onPageLoadFinished = { _, url ->
              if (UrlAllowlist.isAllowedPublicDemoNavigation(url)) {
                loadDeferred.complete(null)
              } else {
                loadDeferred.complete(
                  WebExecutionOutcome.Failed(ErrorCode.BLOCKED_NAVIGATION, "Blocked unexpected public origin.")
                )
              }
            },
            onMainFrameLoadError = { _, description ->
              loadDeferred.complete(
                WebExecutionOutcome.Failed(ErrorCode.NETWORK_UNAVAILABLE, description)
              )
            },
            onBlockedNavigation = { _, blockedUrl ->
              val target = blockedUrl?.take(64).orEmpty()
              loadDeferred.complete(
                WebExecutionOutcome.Failed(
                  ErrorCode.BLOCKED_NAVIGATION,
                  "Blocked unapproved public navigation: $target",
                )
              )
            },
            onRendererFailure = {
              loadDeferred.complete(
                WebExecutionOutcome.Failed(ErrorCode.RENDERER_GONE, "Public demo renderer failed.")
              )
            },
          )
          IsolatedWebViewConfigurator.configurePublicDemo(wv, client)
          wv.loadUrl(UrlAllowlist.PUBLIC_DEMO_URL)
          wv
        }

        val loadFailure = loadDeferred.await()
        if (loadFailure != null) {
          return@withTimeout loadFailure
        }

        val jsDeferred = CompletableDeferred<String?>()
        withContext(Dispatchers.Main.immediate) {
          webView.evaluateJavascript(DomExtractionParser.PUBLIC_DEMO_SCRIPT) { raw ->
            jsDeferred.complete(raw)
          }
        }
        val raw = jsDeferred.await()
        when (val parsed = DomExtractionParser.parsePublicDemo(raw)) {
          is StructuredDomResult.Valid -> WebExecutionOutcome.Succeeded(parsed.json)
          is StructuredDomResult.Invalid -> WebExecutionOutcome.Failed(parsed.code, parsed.reason)
        }
      }
    } catch (_: TimeoutCancellationException) {
      WebExecutionOutcome.Failed(ErrorCode.TIMEOUT, "Public demo timed out after ${timeoutMs / 1000}s.")
    } finally {
      shortLivedWebView?.let { wv ->
        withContext(NonCancellable + Dispatchers.Main.immediate) {
          IsolatedWebViewConfigurator.destroy(wv)
        }
      }
    }
  }
}
