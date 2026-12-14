package com.example

import android.content.Context
import android.net.Uri
import android.webkit.WebResourceRequest
import androidx.test.core.app.ApplicationProvider
import com.example.browser.IsolatedWebViewConfigurator
import com.example.browser.PublicDemoWebViewClient
import com.example.browser.RevaWebViewClient
import com.example.browser.UrlAllowlist
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class RevaWebViewClientTest {

  private fun webRequest(url: String, mainFrame: Boolean): WebResourceRequest =
    object : WebResourceRequest {
      override fun getUrl(): Uri = Uri.parse(url)
      override fun isForMainFrame(): Boolean = mainFrame
      override fun isRedirect(): Boolean = false
      override fun hasGesture(): Boolean = false
      override fun getMethod(): String = "GET"
      override fun getRequestHeaders(): MutableMap<String, String> = mutableMapOf()
    }

  @Test
  fun `local WebViewAssetLoader serves approved assets and returns 403 for unknown paths or external URLs`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val loader = IsolatedWebViewConfigurator.createLocalAssetLoader(context)
    var blockedUrl: String? = null
    var sslErrorMsg: String? = null

    val client = RevaWebViewClient(
      assetLoader = loader,
      onPageLoadStarted = { _, _ -> },
      onPageLoadFinished = { _, _ -> },
      onMainFrameLoadError = { _, desc -> sslErrorMsg = desc },
      onBlockedNavigation = { _, url -> blockedUrl = url },
      onRendererFailure = {},
    )

    val testResp = client.shouldInterceptRequest(null, webRequest(UrlAllowlist.APPROVED_TEST_URL, true))
    assertNotNull(testResp)
    assertTrue(testResp!!.statusCode != 403)
    testResp.data?.close()

    val fixtureResp = client.shouldInterceptRequest(null, webRequest(UrlAllowlist.APPROVED_FIXTURE_URL, true))
    assertNotNull(fixtureResp)
    assertTrue(fixtureResp!!.statusCode != 403)
    fixtureResp.data?.close()

    val unknownLocal = client.shouldInterceptRequest(
      null,
      webRequest("https://appassets.androidplatform.net/assets/unknown.html", true),
    )
    assertEquals(403, unknownLocal?.statusCode)

    val externalRes = client.shouldInterceptRequest(
      null,
      webRequest("https://evil.example/payload.js", false),
    )
    assertEquals(403, externalRes?.statusCode)

    val overridden = client.shouldOverrideUrlLoading(null, webRequest("https://evil.example/", true))
    assertTrue(overridden)
    assertEquals("https://evil.example/", blockedUrl)

    // Verify SSL error fails closed (cancels handler if supplied and reports error)
    client.onReceivedSslError(null, null, null)
    assertNotNull(sslErrorMsg)
    assertTrue(sslErrorMsg!!.contains("SSL/TLS"))
  }

  @Test
  fun `public demo client allows only main-frame https example_com and blocks subresources and redirects`() {
    var blockedUrl: String? = null
    val client = PublicDemoWebViewClient(
      onPageLoadStarted = { _, _ -> },
      onPageLoadFinished = { _, _ -> },
      onMainFrameLoadError = { _, _ -> },
      onBlockedNavigation = { _, url -> blockedUrl = url },
      onRendererFailure = {},
    )

    // Main-frame https://example.com/ passes through to network (null intercept)
    assertNull(client.shouldInterceptRequest(null, webRequest(UrlAllowlist.PUBLIC_DEMO_URL, true)))

    // Subresource or non-example.com returns 403
    assertEquals(
      403,
      client.shouldInterceptRequest(null, webRequest("https://example.com/style.css", false))?.statusCode,
    )
    assertEquals(
      403,
      client.shouldInterceptRequest(null, webRequest("https://cdn.example.net/a.js", false))?.statusCode,
    )

    // Redirect to another origin blocked
    assertTrue(client.shouldOverrideUrlLoading(null, webRequest("https://iana.org/", true)))
    assertEquals("https://iana.org/", blockedUrl)
  }
}
