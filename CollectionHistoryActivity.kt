package com.mydairy.admin

import android.content.Intent
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.mydairy.admin.databinding.ActivityCollectionHistoryBinding
import kotlinx.coroutines.launch

class CollectionHistoryActivity : AppCompatActivity() {
    private lateinit var binding: ActivityCollectionHistoryBinding
    private var csvBuffer = "id,data\n"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityCollectionHistoryBinding.inflate(layoutInflater)
        setContentView(binding.root)

        val token = getSharedPreferences("admin_session", MODE_PRIVATE).getString("access_token", null)
        lifecycleScope.launch {
            val res = SupabaseApiClient.fetchTable(SupabaseConfig.TABLE_COLLECTIONS, "select=*&limit=100", token)
            res.onSuccess { arr ->
                binding.tvHistoryStatus.text = "कुल रिकॉर्ड: ${arr.length()}"
                val sb = StringBuilder()
                val csv = StringBuilder("raw_record\n")
                for (i in 0 until arr.length()) {
                    val row = arr.getJSONObject(i)
                    sb.append("#${i + 1}: $row\n\n")
                    csv.append("\"${row.toString().replace("\"", "\"\"")}\"\n")
                }
                csvBuffer = csv.toString()
                binding.tvHistoryRows.text = if (sb.isEmpty()) "अभी कोई दूध संग्रह रिकॉर्ड नहीं है।" else sb.toString().trim()
            }.onFailure { err ->
                binding.tvHistoryStatus.text = "लोड त्रुटि: ${err.message}"
            }
        }

        binding.btnShareCsv.setOnClickListener {
            val share = Intent(Intent.ACTION_SEND).apply {
                type = "text/csv"
                putExtra(Intent.EXTRA_SUBJECT, "My Dairy Admin Report CSV")
                putExtra(Intent.EXTRA_TEXT, csvBuffer)
            }
            startActivity(Intent.createChooser(share, "CSV रिपोर्ट शेयर करें"))
        }
    }
}
