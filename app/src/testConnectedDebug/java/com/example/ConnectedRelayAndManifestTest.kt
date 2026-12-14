package com.example

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.test.core.app.ApplicationProvider
import com.example.transport.RelayApiClient
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ConnectedRelayAndManifestTest {

  @Test
  fun `connected build declares INTERNET only and enables connected mode`() {
    assertTrue(BuildConfig.CONNECTED_MODE)
    val context = ApplicationProvider.getApplicationContext<Context>()
    val pkg = context.packageManager.getPackageInfo(
      context.packageName,
      PackageManager.GET_PERMISSIONS,
    )
    val perms = pkg.requestedPermissions?.toList().orEmpty()
    assertTrue(perms.contains(Manifest.permission.INTERNET))
    assertFalse(perms.contains(Manifest.permission.ACCESS_NETWORK_STATE))
  }

  @Test
  fun `relay origin validator enforces strict HTTPS origin without paths, userinfo, query, or cleartext`() {
    val valid = RelayApiClient.validateAndNormalizeHttpsOrigin("https://Relay.Example.com:8443/")
    assertTrue(valid.isSuccess)
    assertTrue(valid.getOrThrow() == "https://relay.example.com:8443")

    assertTrue(RelayApiClient.validateAndNormalizeHttpsOrigin("http://relay.example.com:8443").isFailure)
    assertTrue(RelayApiClient.validateAndNormalizeHttpsOrigin("http://127.0.0.1:8443").isFailure)
    assertTrue(RelayApiClient.validateAndNormalizeHttpsOrigin("https://user@relay.example.com").isFailure)
    assertTrue(RelayApiClient.validateAndNormalizeHttpsOrigin("https://relay.example.com/v1").isFailure)
    assertTrue(RelayApiClient.validateAndNormalizeHttpsOrigin("https://relay.example.com?a=1").isFailure)
    assertTrue(RelayApiClient.validateAndNormalizeHttpsOrigin("https://relay.example.com#frag").isFailure)
  }
}
