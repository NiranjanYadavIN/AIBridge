package com.example

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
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
  fun `app name matches RevaBrowser PoC`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val appName = context.getString(R.string.app_name)
    assertEquals("RevaBrowser PoC", appName)
  }

  @Test
  fun `bundled test html asset exists and contains required structure`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val html = context.assets.open("test.html").bufferedReader().use { it.readText() }
    assertTrue(html.contains("<title>RevaBrowser Test</title>"))
    assertTrue(html.contains("id=\"test-code\""))
    assertTrue(html.contains("Content-Security-Policy"))
    assertTrue(html.contains("crypto.getRandomValues"))
    assertFalse(html.contains("https://"))
    assertFalse(html.contains("http://"))
  }

  @Test
  fun `merged manifest declares no internet or network state permissions`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val packageInfo =
      context.packageManager.getPackageInfo(
        context.packageName,
        PackageManager.GET_PERMISSIONS,
      )
    val requestedPermissions = packageInfo.requestedPermissions?.toList().orEmpty()
    assertFalse(requestedPermissions.contains(Manifest.permission.INTERNET))
    assertFalse(requestedPermissions.contains(Manifest.permission.ACCESS_NETWORK_STATE))
  }
}
