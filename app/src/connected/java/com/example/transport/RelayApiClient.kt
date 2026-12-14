package com.example.transport

import java.io.IOException
import java.net.URI
import java.util.concurrent.TimeUnit
import okhttp3.Call
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject

data class LeasedRelayJob(
  val leaseId: String,
  val expiresAtIso: String,
  val rawJobJson: String,
)

sealed interface RelayCallResult<out T> {
  data class Success<T>(val value: T) : RelayCallResult<T>
  data class Unauthorized(val message: String) : RelayCallResult<Nothing>
  data class NetworkFailure(val message: String) : RelayCallResult<Nothing>
  data class ApiFailure(val statusCode: Int, val code: String, val message: String) :
    RelayCallResult<Nothing>
}

/**
 * Hardened HTTPS-only OkHttp client for phone-to-relay communication.
 * Disables redirects, enforces normal TLS trust, never logs secrets, and
 * validates normalized relay origins.
 */
class RelayApiClient {
  private val client: OkHttpClient = OkHttpClient.Builder()
    .followRedirects(false)
    .followSslRedirects(false)
    .connectTimeout(10, TimeUnit.SECONDS)
    .readTimeout(15, TimeUnit.SECONDS)
    .writeTimeout(15, TimeUnit.SECONDS)
    .build()

  @Volatile private var activeCalls = mutableSetOf<Call>()

  fun cancelAllInFlight() {
    val snapshot = synchronized(this) { activeCalls.toList() }
    snapshot.forEach { runCatching { it.cancel() } }
  }

  fun pair(origin: String, pairingSecret: String): RelayCallResult<StoredDeviceCredentials> {
    val bodyJson = JSONObject().put("pairingSecret", pairingSecret).toString()
    val request = Request.Builder()
      .url("$origin/v1/devices/pair")
      .post(bodyJson.toRequestBody(JSON_MEDIA_TYPE))
      .build()
    return executeJson(request) { code, text ->
      if (code in 200..299) {
        val obj = JSONObject(text)
        val deviceId = obj.optString("deviceId", "")
        val deviceToken = obj.optString("deviceToken", "")
        val expiresAt = obj.optString("expiresAt", "")
        if (deviceId.isBlank() || deviceToken.isBlank()) {
          RelayCallResult.ApiFailure(code, "INVALID_RESPONSE", "Relay returned incomplete credentials.")
        } else {
          RelayCallResult.Success(
            StoredDeviceCredentials(
              relayOrigin = origin,
              deviceId = deviceId,
              deviceToken = deviceToken,
              expiresAtIso = expiresAt,
            )
          )
        }
      } else {
        parseError(code, text)
      }
    }
  }

  fun pollNextJob(credentials: StoredDeviceCredentials): RelayCallResult<LeasedRelayJob?> {
    val request = Request.Builder()
      .url("${credentials.relayOrigin}/v1/devices/${credentials.deviceId}/jobs/next")
      .header("Authorization", "Bearer ${credentials.deviceToken}")
      .get()
      .build()
    return executeJson(request) { code, text ->
      when (code) {
        204 -> RelayCallResult.Success(null)
        in 200..299 -> {
          val obj = JSONObject(text)
          val leaseId = obj.optString("leaseId", "")
          val expiresAt = obj.optString("expiresAt", "")
          val jobObj = obj.optJSONObject("job")
          if (leaseId.isBlank() || jobObj == null) {
            RelayCallResult.ApiFailure(code, "INVALID_RESPONSE", "Relay returned malformed leased job.")
          } else {
            RelayCallResult.Success(
              LeasedRelayJob(
                leaseId = leaseId,
                expiresAtIso = expiresAt,
                rawJobJson = jobObj.toString(),
              )
            )
          }
        }
        401, 403 -> RelayCallResult.Unauthorized("Device credentials rejected or revoked.")
        else -> parseError(code, text)
      }
    }
  }

  fun completeJob(
    credentials: StoredDeviceCredentials,
    requestId: String,
    leaseId: String,
    responseJson: JSONObject,
  ): RelayCallResult<Unit> {
    val body = JSONObject()
      .put("leaseId", leaseId)
      .put("response", responseJson)
      .toString()
    val request = Request.Builder()
      .url(
        "${credentials.relayOrigin}/v1/devices/${credentials.deviceId}/jobs/$requestId/complete"
      )
      .header("Authorization", "Bearer ${credentials.deviceToken}")
      .post(body.toRequestBody(JSON_MEDIA_TYPE))
      .build()
    return executeJson(request) { code, text ->
      when (code) {
        in 200..299 -> RelayCallResult.Success(Unit)
        401, 403 -> RelayCallResult.Unauthorized("Device credentials rejected or revoked.")
        else -> parseError(code, text)
      }
    }
  }

  fun isJobCancelledOrTerminal(
    credentials: StoredDeviceCredentials,
    requestId: String,
  ): Boolean {
    val request = Request.Builder()
      .url("${credentials.relayOrigin}/v1/devices/${credentials.deviceId}/jobs/$requestId")
      .header("Authorization", "Bearer ${credentials.deviceToken}")
      .get()
      .build()
    return when (
      val res = executeJson(request) { code, text ->
        if (code in 200..299) {
          val status = JSONObject(text).optString("status", "")
          RelayCallResult.Success(status == "CANCELLED" || status == "EXPIRED")
        } else {
          RelayCallResult.Success(false)
        }
      }
    ) {
      is RelayCallResult.Success -> res.value
      else -> false
    }
  }

  fun revoke(credentials: StoredDeviceCredentials): RelayCallResult<Unit> {
    val request = Request.Builder()
      .url("${credentials.relayOrigin}/v1/devices/${credentials.deviceId}/revoke")
      .header("Authorization", "Bearer ${credentials.deviceToken}")
      .post("{}".toRequestBody(JSON_MEDIA_TYPE))
      .build()
    return executeJson(request) { code, text ->
      when (code) {
        in 200..299, 401, 403 -> RelayCallResult.Success(Unit)
        else -> parseError(code, text)
      }
    }
  }

  private fun <T> executeJson(
    request: Request,
    mapper: (Int, String) -> RelayCallResult<T>,
  ): RelayCallResult<T> {
    val call = client.newCall(request)
    synchronized(this) { activeCalls.add(call) }
    return try {
      call.execute().use { response ->
        val bodyText = response.body?.string().orEmpty()
        mapper(response.code, bodyText)
      }
    } catch (e: IOException) {
      RelayCallResult.NetworkFailure(e.message?.take(120) ?: "Relay unreachable.")
    } catch (e: Exception) {
      RelayCallResult.ApiFailure(0, "INTERNAL_ERROR", e.message?.take(120) ?: "Unexpected client error.")
    } finally {
      synchronized(this) { activeCalls.remove(call) }
    }
  }

  private fun <T> parseError(statusCode: Int, bodyText: String): RelayCallResult<T> {
    return try {
      val obj = JSONObject(bodyText)
      val errObj = obj.optJSONObject("error")
      val code = errObj?.optString("code")?.takeIf { it.isNotBlank() } ?: "HTTP_$statusCode"
      val msg = errObj?.optString("message")?.takeIf { it.isNotBlank() } ?: "HTTP $statusCode"
      RelayCallResult.ApiFailure(statusCode, code, msg.take(200))
    } catch (_: Exception) {
      RelayCallResult.ApiFailure(statusCode, "HTTP_$statusCode", "Relay returned HTTP $statusCode.")
    }
  }

  companion object {
    private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

    fun validateAndNormalizeHttpsOrigin(rawInput: String): Result<String> {
      val trimmed = rawInput.trim().trimEnd('/')
      if (trimmed.isEmpty()) {
        return Result.failure(IllegalArgumentException("Relay HTTPS URL is required."))
      }
      if (trimmed.contains('@') || trimmed.contains('?') || trimmed.contains('#')) {
        return Result.failure(IllegalArgumentException("Relay origin cannot include userinfo, query, or fragment."))
      }
      val uri = try {
        URI(trimmed)
      } catch (_: Exception) {
        return Result.failure(IllegalArgumentException("Malformed relay URL."))
      }
      if (!"https".equals(uri.scheme, ignoreCase = false)) {
        return Result.failure(IllegalArgumentException("Relay URL must use https:// (cleartext http:// is forbidden)."))
      }
      val host = uri.host?.lowercase()
        ?: return Result.failure(IllegalArgumentException("Relay URL must include a valid hostname."))
      if (!uri.userInfo.isNullOrEmpty()) {
        return Result.failure(IllegalArgumentException("Userinfo is not permitted in relay origin."))
      }
      val path = uri.rawPath.orEmpty()
      if (path.isNotEmpty() && path != "/") {
        return Result.failure(IllegalArgumentException("Enter only the base relay origin without a path."))
      }
      val portPart = if (uri.port != -1) ":${uri.port}" else ""
      return Result.success("https://$host$portPart")
    }
  }
}
