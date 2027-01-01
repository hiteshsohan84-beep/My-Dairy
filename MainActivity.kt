package com.mydairy.admin

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.lifecycle.lifecycleScope
import com.mydairy.admin.databinding.ActivityMainBinding
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONObject

class MainActivity : AppCompatActivity() {
    private lateinit var binding: ActivityMainBinding

    private var liveFat: Double? = null
    private var liveSnf: Double? = null
    private var liveClr: Double? = null
    private var liveWater: Double? = null
    private var liveWeightKg: Double? = null
    private var lastRawPacket: String = ""
    private var configuredDensity: Double? = null

    private var simpleBt1Connected: Boolean = false
    private var simpleBt2Connected: Boolean = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ActivityCompat.requestPermissions(
                this,
                arrayOf(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_SCAN),
                20
            )
        }

        updateUiState()
        checkSupabaseConnection()
        startPairStatusLoop()

        binding.btnOpenFarmers.setOnClickListener {
            startActivity(Intent(this, FarmerManagementActivity::class.java))
        }
        binding.btnOpenHistory.setOnClickListener {
            startActivity(Intent(this, CollectionHistoryActivity::class.java))
        }
        binding.btnAdminLogout.setOnClickListener {
            DualBluetoothManager.disconnectAll()
            getSharedPreferences("admin_session", MODE_PRIVATE).edit().clear().apply()
            startActivity(Intent(this, LoginActivity::class.java))
            finish()
        }

        binding.btnBt1.setOnClickListener { pickDevice(1) }
        binding.btnBt2.setOnClickListener { pickDevice(2) }
        binding.btnDisconnectBt1.setOnClickListener {
            DualBluetoothManager.disconnect(1)
            clearAnalyzerReadings()
            updateUiState()
            syncBtStatusToServer("BT-1 disconnected manually")
        }
        binding.btnDisconnectBt2.setOnClickListener {
            DualBluetoothManager.disconnect(2)
            liveWeightKg = null
            updateUiState()
            syncBtStatusToServer("BT-2 disconnected manually")
        }
        binding.btnRefreshStatus.setOnClickListener {
            updateUiState()
            checkSupabaseConnection()
            pollSimpleBtStatusOnce()
        }

        binding.btnSendLiveToServer.setOnClickListener {
            val bt1Pair = isBt1PairReady()
            val bt2Pair = isBt2PairReady()
            if (!bt1Pair && !bt2Pair) {
                Toast.makeText(
                    this,
                    "कोई भी पूरा जोड़ा (Admin+Simple BT-1 या BT-2) जुड़ा नहीं है!",
                    Toast.LENGTH_LONG
                ).show()
                return@setOnClickListener
            }
            pushUnlockedPairsToSupabase(bt1Pair, bt2Pair)
        }
    }

    override fun onDestroy() {
        DualBluetoothManager.disconnectAll()
        super.onDestroy()
    }

    // Independent Pair-by-Pair Lock
    private fun isBt1PairReady(): Boolean = DualBluetoothManager.isConnected(1) && simpleBt1Connected
    private fun isBt2PairReady(): Boolean = DualBluetoothManager.isConnected(2) && simpleBt2Connected

    private fun startPairStatusLoop() {
        lifecycleScope.launch {
            while (isActive) {
                pollSimpleBtStatusOnce()
                delay(4000L)
            }
        }
    }

    private fun pollSimpleBtStatusOnce() {
        val token = getSharedPreferences("admin_session", MODE_PRIVATE).getString("access_token", null)
        lifecycleScope.launch {
            SupabaseApiClient.fetchSimpleAppBtStatus(token).onSuccess { (s1, s2) ->
                simpleBt1Connected = s1
                simpleBt2Connected = s2
                updateUiState()
            }
        }
    }

    private fun clearAnalyzerReadings() {
        liveFat = null; liveSnf = null; liveClr = null; liveWater = null
    }

    private fun updateUiState() {
        val bt1Ok = DualBluetoothManager.isConnected(1)
        val bt2Ok = DualBluetoothManager.isConnected(2)
        val bt1Pair = isBt1PairReady()
        val bt2Pair = isBt2PairReady()
        val anyPairReady = bt1Pair || bt2Pair

        binding.tvBt1Status.text = if (bt1Ok) "BT-1: जुड़ा (${DualBluetoothManager.connectedName(1)})" else "BT-1: Not Connected"
        binding.tvBt2Status.text = if (bt2Ok) "BT-2: जुड़ा (${DualBluetoothManager.connectedName(2)})" else "BT-2: Not Connected"

        val p1 = if (bt1Pair) "BT-1 PAIR: READY" else "BT-1 PAIR: LOCKED"
        val p2 = if (bt2Pair) "BT-2 PAIR: READY" else "BT-2 PAIR: LOCKED"
        binding.tvDualLockBanner.text = "$p1  |  $p2"

        binding.tvFatVal.text = liveFat?.toString() ?: "Waiting for Device"
        binding.tvSnfVal.text = liveSnf?.toString() ?: "Waiting for Device"
        binding.tvClrVal.text = liveClr?.toString() ?: "No Reading"
        binding.tvWaterVal.text = liveWater?.toString() ?: "No Reading"
        binding.tvWeightVal.text = liveWeightKg?.let { "$it KG" } ?: "Waiting for Device"

        val litres = RateCalculator.weightKgToLitres(liveWeightKg, configuredDensity)
        binding.tvLitreVal.text = if (litres != null) String.format("%.2f L", litres) else "Density Required"

        binding.btnSendLiveToServer.isEnabled = anyPairReady
        binding.btnSendLiveToServer.alpha = if (anyPairReady) 1.0f else 0.40f
        binding.btnSendLiveToServer.text = when {
            bt1Pair && bt2Pair -> "दोनों जोड़ों का डेटा भेजें (BT-1 + BT-2)"
            bt1Pair -> "सिर्फ़ BT-1 डेटा भेजें (FAT/SNF)"
            bt2Pair -> "सिर्फ़ BT-2 डेटा भेजें (WEIGHT)"
            else -> "Send लॉक — पूरा जोड़ा जोड़ें"
        }
    }

    @SuppressLint("MissingPermission")
    private fun pickDevice(slot: Int) {
        val title = if (slot == 1) "BT-1 चुनें (Milk Analyzer)" else "BT-2 चुनें (Weight Machine)"
        BluetoothScannerDialog.show(this, title) { selected ->
            run {
                DualBluetoothManager.connect(
                    slot = slot,
                    device = selected,
                    onConnected = { name, _ ->
                        runOnUiThread {
                            updateUiState()
                            syncBtStatusToServer("")
                            Toast.makeText(this, "BT-$slot जुड़ा: $name", Toast.LENGTH_SHORT).show()
                        }
                    },
                    onData = { rawLine ->
                        runOnUiThread {
                            if (DualBluetoothManager.isConnected(slot)) {
                                lastRawPacket = rawLine
                                parseMachineLine(slot, rawLine)
                                updateUiState()
                            }
                        }
                    },
                    onDisconnected = { _, msg ->
                        runOnUiThread {
                            if (slot == 1) clearAnalyzerReadings() else liveWeightKg = null
                            updateUiState()
                            syncBtStatusToServer(msg)
                            Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
                        }
                    }
                )
            }
        }
    }

    private fun parseMachineLine(slot: Int, raw: String) {
        val upper = raw.trim().uppercase()
        fun grab(vararg keys: String): Double? {
            for (k in keys) {
                val m = Regex("""\b$k\s*[:=]\s*([0-9]+(?:\.[0-9]+)?)""").find(upper)
                if (m != null) return m.groupValues[1].toDoubleOrNull()
            }
            return null
        }
        if (slot == 1) {
            grab("FAT", "F")?.let { liveFat = it }
            grab("SNF", "S")?.let { liveSnf = it }
            grab("CLR", "C")?.let { liveClr = it }
            grab("WATER", "WTR")?.let { liveWater = it }
        } else {
            grab("WT", "WEIGHT", "KG", "W")?.let { liveWeightKg = it }
        }
    }

    private fun checkSupabaseConnection() {
        binding.tvSupabaseStatus.text = "Supabase: जाँच हो रही है..."
        lifecycleScope.launch {
            val token = getSharedPreferences("admin_session", MODE_PRIVATE).getString("access_token", null)
            val res = SupabaseApiClient.pingConnection()
            binding.tvSupabaseStatus.text = if (res.isSuccess) {
                "Supabase: Connected (Wi-Fi / Hotspot / Data)"
            } else {
                "Supabase: Error (${res.exceptionOrNull()?.message?.take(60)})"
            }
            if (res.isSuccess) {
                SupabaseApiClient.fetchTable(SupabaseConfig.TABLE_SETTINGS, "select=*&limit=1", token).onSuccess { arr ->
                    if (arr.length() > 0) {
                        val obj = arr.getJSONObject(0)
                        if (obj.has("milk_density") && !obj.isNull("milk_density")) {
                            configuredDensity = obj.optDouble("milk_density").takeIf { it > 0.0 }
                            updateUiState()
                        }
                    }
                }
            }
        }
    }

    private fun syncBtStatusToServer(lastError: String) {
        val token = getSharedPreferences("admin_session", MODE_PRIVATE).getString("access_token", null)
        lifecycleScope.launch {
            val payload = JSONObject().apply {
                put("p_device_label", "MyDairyAdmin")
                put("p_bt1_name", DualBluetoothManager.connectedName(1) ?: "")
                put("p_bt1_mac", DualBluetoothManager.connectedAddress(1) ?: "")
                put("p_bt1_connected", DualBluetoothManager.isConnected(1))
                put("p_bt2_name", DualBluetoothManager.connectedName(2) ?: "")
                put("p_bt2_mac", DualBluetoothManager.connectedAddress(2) ?: "")
                put("p_bt2_connected", DualBluetoothManager.isConnected(2))
                put("p_last_error", lastError)
            }
            SupabaseApiClient.callRpc(SupabaseConfig.RPC_UPDATE_SIMPLE_BT, payload, token)
        }
    }

    /**
     * Pair-by-Pair send: only forwards data from verified matching pairs (BT-1 and/or BT-2).
     */
    private fun pushUnlockedPairsToSupabase(sendBt1: Boolean, sendBt2: Boolean) {
        val token = getSharedPreferences("admin_session", MODE_PRIVATE).getString("access_token", null)
        lifecycleScope.launch {
            val payload = JSONObject().apply {
                put("p_device_slot", if (sendBt1 && sendBt2) 0 else if (sendBt1) 1 else 2)
                put("p_fat", if (sendBt1) (liveFat ?: JSONObject.NULL) else JSONObject.NULL)
                put("p_snf", if (sendBt1) (liveSnf ?: JSONObject.NULL) else JSONObject.NULL)
                put("p_clr", if (sendBt1) (liveClr ?: JSONObject.NULL) else JSONObject.NULL)
                put("p_water_percent", if (sendBt1) (liveWater ?: JSONObject.NULL) else JSONObject.NULL)
                put("p_weight_kg", if (sendBt2) (liveWeightKg ?: JSONObject.NULL) else JSONObject.NULL)
                put("p_dual_bt_verified", sendBt1 && sendBt2)
                put("p_raw_packet", lastRawPacket)
                put("p_device_source", "MyDairyAdmin")
            }
            val res = SupabaseApiClient.callRpc(SupabaseConfig.RPC_SEND_LIVE_READING, payload, token)
            if (res.isSuccess) {
                val msg = when {
                    sendBt1 && sendBt2 -> "दोनों जोड़ों (BT-1 + BT-2) का डेटा भेजा गया!"
                    sendBt1 -> "सिर्फ़ BT-1 (FAT/SNF) डेटा भेजा गया!"
                    else -> "सिर्फ़ BT-2 (WEIGHT) डेटा भेजा गया!"
                }
                Toast.makeText(this@MainActivity, msg, Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(this@MainActivity, "Sync त्रुटि: ${res.exceptionOrNull()?.message}", Toast.LENGTH_LONG).show()
            }
        }
    }
}
