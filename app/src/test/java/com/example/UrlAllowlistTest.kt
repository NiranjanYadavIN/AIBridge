package com.example

import com.example.browser.UrlAllowlist
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UrlAllowlistTest {

  @Test
  fun `allows exact bundled local test url`() {
    assertTrue(UrlAllowlist.isAllowedNavigation("file:///android_asset/test.html"))
    assertTrue(UrlAllowlist.isAllowedResource("file:///android_asset/test.html"))
  }

  @Test
  fun `blocks external http and https urls`() {
    assertFalse(UrlAllowlist.isAllowedNavigation("https://example.com"))
    assertFalse(UrlAllowlist.isAllowedNavigation("http://localhost:8080/test.html"))
    assertFalse(UrlAllowlist.isAllowedResource("https://cdn.example.com/script.js"))
  }

  @Test
  fun `blocks unapproved local paths query strings fragments and schemes`() {
    assertFalse(UrlAllowlist.isAllowedNavigation(null as String?))
    assertFalse(UrlAllowlist.isAllowedNavigation(null as android.net.Uri?))
    assertFalse(UrlAllowlist.isAllowedNavigation(""))
    assertFalse(UrlAllowlist.isAllowedNavigation("file:///android_asset/other.html"))
    assertFalse(UrlAllowlist.isAllowedNavigation("file:///android_asset/test.html?foo=bar"))
    assertFalse(UrlAllowlist.isAllowedNavigation("file:///android_asset/test.html#frag"))
    assertFalse(UrlAllowlist.isAllowedNavigation("file:///sdcard/test.html"))
    assertFalse(UrlAllowlist.isAllowedNavigation("content://com.example/test.html"))
    assertFalse(UrlAllowlist.isAllowedNavigation("javascript:alert(1)"))
    assertFalse(UrlAllowlist.isAllowedNavigation("data:text/html,<h1>hi</h1>"))
  }
}
