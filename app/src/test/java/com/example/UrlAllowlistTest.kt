package com.example

import com.example.browser.UrlAllowlist
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class UrlAllowlistTest {

  @Test
  fun `allows exact bundled local test and automation fixture urls`() {
    assertTrue(UrlAllowlist.isAllowedNavigation(UrlAllowlist.APPROVED_TEST_URL))
    assertTrue(UrlAllowlist.isAllowedResource(UrlAllowlist.APPROVED_TEST_URL))
    assertTrue(UrlAllowlist.isAllowedNavigation(UrlAllowlist.APPROVED_FIXTURE_URL))
    assertTrue(UrlAllowlist.isAllowedResource(UrlAllowlist.APPROVED_FIXTURE_URL))
  }

  @Test
  fun `blocks external urls from local WebView and enforces exact public demo url`() {
    assertFalse(UrlAllowlist.isAllowedNavigation("https://example.com/"))
    assertFalse(UrlAllowlist.isAllowedNavigation("http://localhost:8080/test.html"))
    assertFalse(UrlAllowlist.isAllowedResource("https://cdn.example.com/script.js"))

    assertTrue(UrlAllowlist.isAllowedPublicDemoNavigation("https://example.com/"))
    assertFalse(UrlAllowlist.isAllowedPublicDemoNavigation("http://example.com/"))
    assertFalse(UrlAllowlist.isAllowedPublicDemoNavigation("https://example.com"))
    assertFalse(UrlAllowlist.isAllowedPublicDemoNavigation("https://example.com/other"))
    assertFalse(UrlAllowlist.isAllowedPublicDemoNavigation("https://sub.example.com/"))
    assertFalse(UrlAllowlist.isAllowedPublicDemoNavigation("https://example.com:443/"))
    assertFalse(UrlAllowlist.isAllowedPublicDemoNavigation("https://user@example.com/"))
    assertFalse(UrlAllowlist.isAllowedPublicDemoNavigation("https://example.com/?a=1"))
  }

  @Test
  fun `blocks unapproved local paths query strings fragments ports userinfo and schemes`() {
    assertFalse(UrlAllowlist.isAllowedNavigation(null as String?))
    assertFalse(UrlAllowlist.isAllowedNavigation(null as android.net.Uri?))
    assertFalse(UrlAllowlist.isAllowedNavigation(""))
    assertFalse(UrlAllowlist.isAllowedNavigation("file:///android_asset/test.html"))
    assertFalse(UrlAllowlist.isAllowedNavigation("https://appassets.androidplatform.net/assets/other.html"))
    assertFalse(UrlAllowlist.isAllowedNavigation("https://appassets.androidplatform.net/assets/test.html?foo=bar"))
    assertFalse(UrlAllowlist.isAllowedNavigation("https://appassets.androidplatform.net/assets/test.html#frag"))
    assertFalse(UrlAllowlist.isAllowedNavigation("https://appassets.androidplatform.net:443/assets/test.html"))
    assertFalse(UrlAllowlist.isAllowedNavigation("https://user@appassets.androidplatform.net/assets/test.html"))
    assertFalse(UrlAllowlist.isAllowedNavigation("file:///sdcard/test.html"))
    assertFalse(UrlAllowlist.isAllowedNavigation("content://com.example/test.html"))
    assertFalse(UrlAllowlist.isAllowedNavigation("javascript:alert(1)"))
    assertFalse(UrlAllowlist.isAllowedNavigation("data:text/html,<h1>hi</h1>"))
  }
}
