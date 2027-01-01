package com.mydairy.admin

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * Lightweight Supabase REST/RPC client using EXISTING SupabaseConfig.kt.
 * Uses only publishable/anon key (never service_role).
 */
object SupabaseApiClient {
    private val jsonMedia = "application/json; charset=utf-8".toMediaType()
    private val http = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

    private fun baseHeaders(accessToken: String? = null): Request.Builder =
        Request.Builder()
            .header("apikey", SupabaseConfig.SUPABASE_ANON_KEY)
            .header("Authorization", "Bearer ${accessToken ?: SupabaseConfig.SUPABASE_ANON_KEY}")
            .header("Content-Type", "application/json")

    suspend fun pingConnection(): Result<Boolean> = withContext(Dispatchers.IO) {
        try {
            val url = "${SupabaseConfig.SUPABASE_URL}/rest/v1/${SupabaseConfig.TABLE_SETTINGS}?select=*&limit=1"
            val req = baseHeaders().url(url).get().build()
            http.newCall(req).execute().use { res ->
                if (res.isSuccessful) Result.success(true)
                else Result.failure(RuntimeException("Supabase HTTP ${res.code}"))
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Checks Simple app's live BT-1 & BT-2 status from Supabase device_link_status
     * so Admin can enforce the strict 4-way lock (all 4 Bluetooths connected before Send).
     */
    suspend fun fetchSimpleAppBtStatus(accessToken: String? = null): Result<Pair<Boolean, Boolean>> =
        withContext(Dispatchers.IO) {
            try {
                val url = "${SupabaseConfig.SUPABASE_URL}/rest/v1/${SupabaseConfig.TABLE_LINK_STATUS}?select=*&device_label=eq.MyDairySimple&limit=1"
                val req = baseHeaders(accessToken).url(url).get().build()
                http.newCall(req).execute().use { res ->
                    val body = res.body?.string().orEmpty()
                    if (!res.isSuccessful) return@withContext Result.failure(RuntimeException("HTTP ${res.code}"))
                    val arr = JSONArray(body.ifBlank { "[]" })
                    if (arr.length() == 0) return@withContext Result.success(false to false)
                    val row = arr.getJSONObject(0)
                    val sBt1 = row.optBoolean("bt1_connected", false)
                    val sBt2 = row.optBoolean("bt2_connected", false)
                    Result.success(sBt1 to sBt2)
                }
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    suspend fun fetchTable(table: String, query: String = "select=*&limit=50", accessToken: String? = null): Result<JSONArray> =
        withContext(Dispatchers.IO) {
            try {
                val url = "${SupabaseConfig.SUPABASE_URL}/rest/v1/$table?$query"
                val req = baseHeaders(accessToken).url(url).get().build()
                http.newCall(req).execute().use { res ->
                    val body = res.body?.string().orEmpty()
                    if (res.isSuccessful) Result.success(if (body.isBlank()) JSONArray() else JSONArray(body))
                    else Result.failure(RuntimeException("HTTP ${res.code}: $body"))
                }
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    suspend fun callRpc(rpcName: String, payload: JSONObject, accessToken: String? = null): Result<String> =
        withContext(Dispatchers.IO) {
            try {
                val url = "${SupabaseConfig.SUPABASE_URL}/rest/v1/rpc/$rpcName"
                val req = baseHeaders(accessToken)
                    .url(url)
                    .post(payload.toString().toRequestBody(jsonMedia))
                    .build()
                http.newCall(req).execute().use { res ->
                    val body = res.body?.string().orEmpty()
                    if (res.isSuccessful) Result.success(body)
                    else Result.failure(RuntimeException("RPC $rpcName HTTP ${res.code}: $body"))
                }
            } catch (e: Exception) {
                Result.failure(e)
            }
        }
}
