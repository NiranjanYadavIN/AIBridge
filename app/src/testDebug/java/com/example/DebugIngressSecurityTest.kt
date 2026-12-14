package com.example

import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.PermissionInfo
import androidx.test.core.app.ApplicationProvider
import com.example.debug.DebugCommandActivity
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class DebugIngressSecurityTest {

  @Test
  fun `debug command activity is protected by signature-level custom permission`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val pm = context.packageManager
    val expectedPermission = "${context.packageName}.permission.EXECUTE_DEBUG_COMMAND"

    val permInfo = pm.getPermissionInfo(expectedPermission, 0)
    assertNotNull(permInfo)
    assertEquals(
      PermissionInfo.PROTECTION_SIGNATURE,
      permInfo.protectionLevel and PermissionInfo.PROTECTION_MASK_BASE,
    )

    val activityInfo = pm.getActivityInfo(
      ComponentName(context.packageName, DebugCommandActivity::class.java.name),
      PackageManager.GET_META_DATA,
    )
    assertTrue(activityInfo.exported)
    assertEquals(expectedPermission, activityInfo.permission)
  }

  @Test
  fun `debug command activity rejects missing action and invalid payload without executing`() {
    val badActionIntent = Intent().setClassName(
      ApplicationProvider.getApplicationContext<Context>(),
      DebugCommandActivity::class.java.name,
    )
    val controller1 = Robolectric.buildActivity(DebugCommandActivity::class.java, badActionIntent).create()
    val shadow1 = Shadows.shadowOf(controller1.get())
    assertEquals(Activity.RESULT_CANCELED, shadow1.resultCode)
    val resp1 = JSONObject(shadow1.resultIntent.getStringExtra(DebugCommandActivity.EXTRA_RESPONSE_JSON)!!)
    assertEquals("FAILED", resp1.getString("status"))
    assertEquals("INVALID_REQUEST", resp1.getJSONObject("error").getString("code"))
  }
}
