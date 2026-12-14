package com.example

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class OfflineFlavorManifestTest {

  @Test
  fun `offline build excludes connected mode and all network permissions`() {
    assertFalse(BuildConfig.CONNECTED_MODE)
    val context = ApplicationProvider.getApplicationContext<Context>()
    val pkg = context.packageManager.getPackageInfo(
      context.packageName,
      PackageManager.GET_PERMISSIONS,
    )
    val perms = pkg.requestedPermissions?.toList().orEmpty()
    assertFalse(perms.contains(Manifest.permission.INTERNET))
    assertFalse(perms.contains(Manifest.permission.ACCESS_NETWORK_STATE))
  }
}
