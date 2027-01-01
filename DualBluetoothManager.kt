package com.mydairy.admin

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothSocket
import java.io.BufferedReader
import java.io.IOException
import java.io.InputStreamReader
import java.util.UUID
import kotlin.concurrent.thread

/**
 * Complete Dual Bluetooth (SPP/RFCOMM) Manager for My Dairy Admin:
 * - Two completely independent Bluetooth slots (BT-1 Analyzer, BT-2 Weight Scale)
 * - Blocks assigning the exact same MAC address to both slots
 * - Checks Bluetooth ON/OFF state before attempting connection
 * - Line-buffered reading supporting \n, \r, and \r\n RS232 frames
 * - Automatic reconnect (up to 3 retries) if a connection drops unexpectedly
 * - Freshness timestamp per slot so stale readings are never reused
 */
object DualBluetoothManager {
    private val SPP_UUID: UUID = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")

    private var socket1: BluetoothSocket? = null
    private var socket2: BluetoothSocket? = null
    private var addr1: String? = null
    private var addr2: String? = null
    private var name1: String? = null
    private var name2: String? = null

    @Volatile private var run1 = false
    @Volatile private var run2 = false
    @Volatile private var manualDisconnect1 = false
    @Volatile private var manualDisconnect2 = false
    @Volatile private var lastDataAt1: Long = 0L
    @Volatile private var lastDataAt2: Long = 0L

    fun isBluetoothEnabled(): Boolean = BluetoothAdapter.getDefaultAdapter()?.isEnabled == true

    @SuppressLint("MissingPermission")
    fun pairedDevices(): List<BluetoothDevice> {
        val adapter = BluetoothAdapter.getDefaultAdapter() ?: return emptyList()
        if (!adapter.isEnabled) return emptyList()
        return adapter.bondedDevices?.toList() ?: emptyList()
    }

    fun isConnected(slot: Int): Boolean =
        (if (slot == 1) socket1 else socket2)?.isConnected == true

    fun areBothConnected(): Boolean = isConnected(1) && isConnected(2)

    fun connectedAddress(slot: Int): String? = if (slot == 1) addr1 else addr2
    fun connectedName(slot: Int): String? = if (slot == 1) name1 else name2
    fun lastDataTimestamp(slot: Int): Long = if (slot == 1) lastDataAt1 else lastDataAt2

    fun hasFreshDualReadings(maxAgeMs: Long = 20_000L, nowMs: Long = System.currentTimeMillis()): Boolean {
        if (!areBothConnected()) return false
        return lastDataAt1 > 0L && lastDataAt2 > 0L &&
            (nowMs - lastDataAt1) <= maxAgeMs && (nowMs - lastDataAt2) <= maxAgeMs
    }

    @SuppressLint("MissingPermission")
    fun connect(
        slot: Int,
        device: BluetoothDevice,
        onConnected: (deviceName: String, macAddress: String) -> Unit,
        onData: (rawLine: String) -> Unit,
        onDisconnected: (slot: Int, reason: String) -> Unit
    ) {
        if (!isBluetoothEnabled()) {
            onDisconnected(slot, "Bluetooth बंद है। कृपया पहले Bluetooth ON करें।")
            return
        }

        val otherAddr = if (slot == 1) addr2 else addr1
        if (otherAddr != null && otherAddr.equals(device.address, ignoreCase = true)) {
            onDisconnected(slot, "यह डिवाइस पहले से दूसरे Bluetooth स्लॉट से जुड़ा है। अलग डिवाइस चुनें।")
            return
        }

        if (slot == 1) manualDisconnect1 = false else manualDisconnect2 = false

        thread(name = "DairyAdmin-BT-$slot") {
            var attempt = 0
            val maxRetries = 3

            while (attempt <= maxRetries) {
                if (if (slot == 1) manualDisconnect1 else manualDisconnect2) break
                try {
                    closeSocketOnly(slot)
                    val sock = device.createRfcommSocketToServiceRecord(SPP_UUID)
                    BluetoothAdapter.getDefaultAdapter()?.cancelDiscovery()
                    sock.connect()

                    val devName = device.name ?: device.address
                    if (slot == 1) {
                        socket1 = sock; addr1 = device.address; name1 = devName; run1 = true; lastDataAt1 = 0L
                    } else {
                        socket2 = sock; addr2 = device.address; name2 = devName; run2 = true; lastDataAt2 = 0L
                    }
                    attempt = 0 // Reset retry counter on successful connect
                    onConnected(devName, device.address)

                    val reader = BufferedReader(InputStreamReader(sock.inputStream, Charsets.UTF_8))
                    while ((if (slot == 1) run1 else run2) && sock.isConnected) {
                        val line = reader.readLine() ?: break
                        val trimmed = line.trim()
                        if (trimmed.isNotEmpty()) {
                            val now = System.currentTimeMillis()
                            if (slot == 1) lastDataAt1 = now else lastDataAt2 = now
                            if (areBothConnected()) {
                                onData(trimmed)
                            }
                        }
                    }

                    if (if (slot == 1) manualDisconnect1 else manualDisconnect2) {
                        break
                    }
                } catch (e: IOException) {
                    closeSocketOnly(slot)
                    if (attempt >= maxRetries || (if (slot == 1) manualDisconnect1 else manualDisconnect2)) {
                        disconnect(slot)
                        onDisconnected(slot, e.message ?: "BT-$slot कनेक्शन टूट गया।")
                        return@thread
                    }
                }

                attempt++
                if (attempt <= maxRetries && !(if (slot == 1) manualDisconnect1 else manualDisconnect2)) {
                    try { Thread.sleep(3000L) } catch (_: InterruptedException) { break }
                }
            }

            if (!(if (slot == 1) manualDisconnect1 else manualDisconnect2)) {
                disconnect(slot)
                onDisconnected(slot, "BT-$slot कनेक्शन बंद हो गया।")
            }
        }
    }

    fun sendIfBothConnected(slot: Int, payload: String): Boolean {
        if (!areBothConnected()) return false
        val sock = if (slot == 1) socket1 else socket2
        if (sock == null || !sock.isConnected) return false
        return try {
            sock.outputStream.write(payload.toByteArray(Charsets.UTF_8))
            sock.outputStream.flush()
            true
        } catch (_: IOException) {
            false
        }
    }

    private fun closeSocketOnly(slot: Int) {
        try {
            if (slot == 1) { run1 = false; socket1?.close(); socket1 = null }
            else { run2 = false; socket2?.close(); socket2 = null }
        } catch (_: IOException) {}
    }

    fun disconnect(slot: Int) {
        if (slot == 1) {
            manualDisconnect1 = true; run1 = false; addr1 = null; name1 = null; lastDataAt1 = 0L
        } else {
            manualDisconnect2 = true; run2 = false; addr2 = null; name2 = null; lastDataAt2 = 0L
        }
        closeSocketOnly(slot)
    }

    fun disconnectAll() {
        disconnect(1)
        disconnect(2)
    }
}
