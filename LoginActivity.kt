package com.mydairy.admin

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.mydairy.admin.databinding.ActivityLoginBinding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

/**
 * Connected directly to EXISTING Supabase project "My Dariy":
 * - Authenticates via Supabase Auth (/auth/v1/token?grant_type=password)
 * - Verifies admin access via existing RPC is_admin() and table public.admin_users
 */
class LoginActivity : AppCompatActivity() {
    private lateinit var binding: ActivityLoginBinding
    private val http = OkHttpClient()
    private val jsonMedia = "application/json; charset=utf-8".toMediaType()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val prefs = getSharedPreferences("admin_session", MODE_PRIVATE)
        if (!prefs.getString("access_token", null).isNullOrBlank()) {
            openDashboard()
            return
        }

        binding = ActivityLoginBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.btnAdminLogin.setOnClickListener {
            val email = binding.etEmail.text.toString().trim()
            val password = binding.etPassword.text.toString()
            if (email.isBlank() || password.isBlank()) {
                binding.tvLoginError.text = "ईमेल और पासवर्ड दोनों भरें।"
                return@setOnClickListener
            }
            binding.tvLoginError.text = ""
            binding.btnAdminLogin.isEnabled = false
            performLogin(email, password)
        }
    }

    private fun performLogin(email: String, password: String) {
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                try {
                    val authUrl = "${SupabaseConfig.SUPABASE_URL}/auth/v1/token?grant_type=password"
                    val body = JSONObject().put("email", email).put("password", password).toString()
                    val authReq = Request.Builder()
                        .url(authUrl)
                        .header("apikey", SupabaseConfig.SUPABASE_ANON_KEY)
                        .header("Content-Type", "application/json")
                        .post(body.toRequestBody(jsonMedia))
                        .build()

                    val authRes = http.newCall(authReq).execute()
                    val authBody = authRes.body?.string().orEmpty()
                    if (!authRes.isSuccessful) {
                        return@withContext Result.failure<Triple<String, String, String>>(
                            RuntimeException("लॉगिन अस्वीकृत (HTTP ${authRes.code})")
                        )
                    }

                    val json = JSONObject(authBody)
                    val token = json.getString("access_token")
                    val userId = json.getJSONObject("user").getString("id")

                    // Check existing RPC is_admin()
                    val isAdminReq = Request.Builder()
                        .url("${SupabaseConfig.SUPABASE_URL}/rest/v1/rpc/is_admin")
                        .header("apikey", SupabaseConfig.SUPABASE_ANON_KEY)
                        .header("Authorization", "Bearer $token")
                        .header("Content-Type", "application/json")
                        .post("{}".toRequestBody(jsonMedia))
                        .build()
                    val isAdminRes = http.newCall(isAdminReq).execute()
                    val isAdminBody = isAdminRes.body?.string()?.trim().orEmpty()

                    // Also inspect existing table public.admin_users
                    val roleUrl = "${SupabaseConfig.SUPABASE_URL}/rest/v1/admin_users?limit=1"
                    val roleReq = Request.Builder()
                        .url(roleUrl)
                        .header("apikey", SupabaseConfig.SUPABASE_ANON_KEY)
                        .header("Authorization", "Bearer $token")
                        .get()
                        .build()
                    val roleRes = http.newCall(roleReq).execute()
                    val roleArr = JSONArray(roleRes.body?.string().orEmpty().ifBlank { "[]" })

                    val allowed = isAdminBody.equals("true", ignoreCase = true) || roleArr.length() > 0
                    if (!allowed) {
                        return@withContext Result.failure(
                            RuntimeException("इस खाते को Admin अधिकार नहीं है।")
                        )
                    }

                    Result.success(Triple(token, "ADMIN", userId))
                } catch (e: Exception) {
                    Result.failure(e)
                }
            }

            binding.btnAdminLogin.isEnabled = true
            result.onSuccess { (token, role, userId) ->
                getSharedPreferences("admin_session", MODE_PRIVATE).edit()
                    .putString("access_token", token)
                    .putString("role", role)
                    .putString("user_id", userId)
                    .apply()
                Toast.makeText(this@LoginActivity, "Admin लॉगिन सफल!", Toast.LENGTH_SHORT).show()
                openDashboard()
            }.onFailure { err ->
                binding.tvLoginError.text = err.message ?: "लॉगिन विफल।"
            }
        }
    }

    private fun openDashboard() {
        startActivity(Intent(this, MainActivity::class.java))
        finish()
    }
}
