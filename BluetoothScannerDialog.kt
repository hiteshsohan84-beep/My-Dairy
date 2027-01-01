package com.mydairy.admin

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.widget.ArrayAdapter
import android.widget.Toast
import androidx.appcompat.app.AlertDialog

/**
 * Real Bluetooth Discovery Helper:
 * - Immediately lists already paired (bonded) devices
 * - Starts genuine Android BluetoothAdapter.startDiscovery() to scan nearby unpaired devices
 * - Safely unregisters receiver when dialog closes (zero leaks, zero demo devices)
 */
object BluetoothScannerDialog {
    @SuppressLint("MissingPermission")
    fun show(
        context: Context,
        title: String,
        onSelected: (BluetoothDevice) -> Unit
    ) {
        val adapter = BluetoothAdapter.getDefaultAdapter()
        if (adapter == null) {
            Toast.makeText(context, "इस फोन में Bluetooth उपलब्ध नहीं है।", Toast.LENGTH_LONG).show()
            return
        }
        if (!adapter.isEnabled) {
            Toast.makeText(context, "Bluetooth बंद है। पहले Settings में Bluetooth ON करें।", Toast.LENGTH_LONG).show()
            return
        }

        val devices = mutableListOf<BluetoothDevice>()
        val labels = mutableListOf<String>()
        val seenMacs = mutableSetOf<String>()

        fun addDevice(dev: BluetoothDevice, tag: String) {
            val mac = dev.address ?: return
            if (!seenMacs.add(mac.uppercase())) return
            devices.add(dev)
            val name = try { dev.name } catch (_: SecurityException) { null } ?: "Bluetooth Device"
            labels.add("$name ($mac) [$tag]")
        }

        try {
            adapter.bondedDevices?.forEach { addDevice(it, "Paired") }
        } catch (_: SecurityException) {
            Toast.makeText(context, "कृपया Bluetooth Scan / Connect परमिशन दें।", Toast.LENGTH_LONG).show()
            return
        }

        val listAdapter = ArrayAdapter(context, android.R.layout.simple_list_item_1, labels)
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                if (intent?.action == BluetoothDevice.ACTION_FOUND) {
                    val dev: BluetoothDevice? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
                    } else {
                        @Suppress("DEPRECATION")
                        intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
                    }
                    if (dev != null) {
                        val before = devices.size
                        addDevice(dev, "Nearby")
                        if (devices.size > before) listAdapter.notifyDataSetChanged()
                    }
                }
            }
        }

        var registered = false
        try {
            context.registerReceiver(receiver, IntentFilter(BluetoothDevice.ACTION_FOUND))
            registered = true
            adapter.cancelDiscovery()
            adapter.startDiscovery()
        } catch (_: SecurityException) {
            Toast.makeText(context, "Bluetooth स्कैन शुरू करने की अनुमति नहीं है।", Toast.LENGTH_LONG).show()
        }

        val dialog = AlertDialog.Builder(context)
            .setTitle("$title (Real Scan चालू...)")
            .setAdapter(listAdapter) { _, idx ->
                try { adapter.cancelDiscovery() } catch (_: SecurityException) {}
                onSelected(devices[idx])
            }
            .setNegativeButton("बंद करें") { _, _ ->
                try { adapter.cancelDiscovery() } catch (_: SecurityException) {}
            }
            .create()

        dialog.setOnDismissListener {
            try { adapter.cancelDiscovery() } catch (_: SecurityException) {}
            if (registered) {
                try { context.unregisterReceiver(receiver) } catch (_: IllegalArgumentException) {}
            }
        }
        dialog.show()
    }
}
