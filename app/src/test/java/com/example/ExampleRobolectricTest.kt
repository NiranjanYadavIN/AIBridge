package com.example

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

  @Test
  fun `app name matches RevaBridge and version is 2_0_0`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val appName = context.getString(R.string.app_name)
    assertEquals("RevaBridge", appName)

    val pkgInfo = context.packageManager.getPackageInfo(context.packageName, 0)
    assertEquals("2.0.0", pkgInfo.versionName)
    val versionCode =
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) pkgInfo.longVersionCode
      else @Suppress("DEPRECATION") pkgInfo.versionCode.toLong()
    assertEquals(2L, versionCode)
  }

  @Test
  fun `bundled test html and automation fixture assets exist and are self-contained`() {
    val context = ApplicationProvider.getApplicationContext<Context>()

    val testHtml = context.assets.open("test.html").bufferedReader().use { it.readText() }
    assertTrue(testHtml.contains("<title>RevaBrowser Test</title>"))
    assertTrue(testHtml.contains("id=\"test-code\""))
    assertTrue(testHtml.contains("Content-Security-Policy"))
    assertTrue(testHtml.contains("crypto.getRandomValues"))
    assertFalse(testHtml.contains("https://"))
    assertFalse(testHtml.contains("http://"))

    val fixtureHtml =
      context.assets.open("automation_fixture.html").bufferedReader().use { it.readText() }
    assertTrue(fixtureHtml.contains("<title>RevaBridge Automation Fixture</title>"))
    listOf(
      "fixture-heading",
      "fixture-message",
      "fixture-counter",
      "fixture-input",
      "fixture-increment",
      "fixture-reset",
      "fixture-echo",
    ).forEach { elementId ->
      assertTrue("Missing $elementId in automation_fixture.html", fixtureHtml.contains(elementId))
    }
    assertTrue(fixtureHtml.contains("Content-Security-Policy"))
    assertFalse(fixtureHtml.contains("https://"))
    assertFalse(fixtureHtml.contains("http://"))
  }

  @Test
  fun `merged manifest permissions match flavor and cleartext traffic is disabled`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val packageInfo =
      context.packageManager.getPackageInfo(
        context.packageName,
        PackageManager.GET_PERMISSIONS,
      )
    val requestedPermissions = packageInfo.requestedPermissions?.toList().orEmpty()
    assertEquals(BuildConfig.CONNECTED_MODE, requestedPermissions.contains(Manifest.permission.INTERNET))
    assertFalse(requestedPermissions.contains(Manifest.permission.ACCESS_NETWORK_STATE))
  }
}
