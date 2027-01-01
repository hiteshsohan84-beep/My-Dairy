package com.mydairy.admin

import android.os.Bundle
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.mydairy.admin.databinding.ActivityFarmerManagementBinding
import kotlinx.coroutines.launch
import org.json.JSONObject

/**
 * Exact match to live Supabase RPC:
 * register_customer(p_full_name, p_phone, p_dairy_code, p_village, p_address)
 */
class FarmerManagementActivity : AppCompatActivity() {
    private lateinit var binding: ActivityFarmerManagementBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityFarmerManagementBinding.inflate(layoutInflater)
        setContentView(binding.root)

        val token = getSharedPreferences("admin_session", MODE_PRIVATE).getString("access_token", null)
        loadFarmers(token)

        binding.btnAddFarmer.setOnClickListener {
            val name = binding.etFarmerName.text.toString().trim()
            val mobile = binding.etFarmerMobile.text.toString().trim()
            val dairyCode = binding.etCenterCode.text.toString().trim()
            val village = binding.etMemberId.text.toString().trim()
            val address = binding.etFarmerEmail.text.toString().trim()

            if (name.isBlank() || mobile.isBlank()) {
                Toast.makeText(this, "किसान का नाम और मोबाइल नंबर आवश्यक है।", Toast.LENGTH_LONG).show()
                return@setOnClickListener
            }

            lifecycleScope.launch {
                val payload = JSONObject().apply {
                    put("p_full_name", name)
                    put("p_phone", mobile)
                    put("p_dairy_code", dairyCode.ifBlank { "MAIN" })
                    put("p_village", village)
                    put("p_address", address)
                }
                val res = SupabaseApiClient.callRpc(SupabaseConfig.RPC_REGISTER, payload, token)
                res.onSuccess {
                    Toast.makeText(this@FarmerManagementActivity, "किसान जुड़ गया!", Toast.LENGTH_SHORT).show()
                    binding.etFarmerName.text?.clear()
                    binding.etFarmerMobile.text?.clear()
                    loadFarmers(token)
                }.onFailure { err ->
                    Toast.makeText(this@FarmerManagementActivity, "त्रुटि: ${err.message}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun loadFarmers(token: String?) {
        lifecycleScope.launch {
            val res = SupabaseApiClient.fetchTable(SupabaseConfig.TABLE_MEMBERS, "select=*&limit=100", token)
            res.onSuccess { arr ->
                binding.tvFarmerListStatus.text = "कुल किसान (members): ${arr.length()}"
                val sb = StringBuilder()
                for (i in 0 until arr.length()) {
                    sb.append("#${i + 1}: ${arr.getJSONObject(i)}\n\n")
                }
                binding.tvFarmerList.text = if (sb.isEmpty()) "अभी कोई किसान नहीं है।" else sb.toString().trim()
            }.onFailure { err ->
                binding.tvFarmerListStatus.text = "लोड त्रुटि: ${err.message}"
            }
        }
    }
}
