package com.kudari.app.data.garage

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.os.Build
import android.util.Log
import com.google.android.gms.nearby.Nearby
import com.google.android.gms.nearby.connection.AdvertisingOptions
import com.google.android.gms.nearby.connection.ConnectionInfo
import com.google.android.gms.nearby.connection.ConnectionLifecycleCallback
import com.google.android.gms.nearby.connection.ConnectionResolution
import com.google.android.gms.nearby.connection.DiscoveredEndpointInfo
import com.google.android.gms.nearby.connection.DiscoveryOptions
import com.google.android.gms.nearby.connection.EndpointDiscoveryCallback
import com.google.android.gms.nearby.connection.Payload
import com.google.android.gms.nearby.connection.PayloadCallback
import com.google.android.gms.nearby.connection.PayloadTransferUpdate
import com.google.android.gms.nearby.connection.Strategy

/**
 * [SwapLink] over Google's Nearby Connections: Bluetooth and Wi-Fi straight between the phones,
 * encrypted, with no internet and no server. The caller asks for [permissions] first.
 */
@SuppressLint("MissingPermission")
class NearbySwapLink(context: Context) : SwapLink {
    private val client by lazy { Nearby.getConnectionsClient(context.applicationContext) }
    private var events: SwapLink.Events? = null

    override fun advertise(name: String, events: SwapLink.Events) {
        this.events = events
        client.startAdvertising(name, SERVICE, connections(events), AdvertisingOptions.Builder().setStrategy(STRATEGY).build())
            .addOnFailureListener { unavailable(events, it) }
    }

    override fun search(events: SwapLink.Events) {
        this.events = events
        val found = object : EndpointDiscoveryCallback() {
            override fun onEndpointFound(phone: String, info: DiscoveredEndpointInfo) = events.onFound(phone, info.endpointName)
            override fun onEndpointLost(phone: String) = Unit
        }
        client.startDiscovery(SERVICE, found, DiscoveryOptions.Builder().setStrategy(STRATEGY).build())
            .addOnFailureListener { unavailable(events, it) }
    }

    override fun stopSearch() = client.stopDiscovery()

    override fun connect(phone: String) {
        val events = events ?: return
        // The name is seen before the code is checked, so it says nothing about the driver.
        client.requestConnection("Kudari", phone, connections(events)).addOnFailureListener {
            Log.w(TAG, "Could not ask to connect: ${it.message}")
            events.onClosed(phone)
        }
    }

    override fun accept(phone: String) {
        val events = events ?: return
        val messages = object : PayloadCallback() {
            override fun onPayloadReceived(phone: String, payload: Payload) {
                // Only short messages are ever used, so a file or a stream is ignored.
                payload.asBytes()?.let { events.onMessage(phone, it) }
            }

            override fun onPayloadTransferUpdate(phone: String, update: PayloadTransferUpdate) = Unit
        }
        client.acceptConnection(phone, messages).addOnFailureListener { events.onClosed(phone) }
    }

    override fun reject(phone: String) {
        client.rejectConnection(phone)
    }

    override fun send(phone: String, bytes: ByteArray) {
        client.sendPayload(phone, Payload.fromBytes(bytes))
    }

    override fun disconnect(phone: String) = client.disconnectFromEndpoint(phone)

    override fun close() {
        if (events == null) return
        events = null
        client.stopAdvertising()
        client.stopDiscovery()
        client.stopAllEndpoints()
    }

    private fun connections(events: SwapLink.Events) = object : ConnectionLifecycleCallback() {
        override fun onConnectionInitiated(phone: String, info: ConnectionInfo) =
            events.onConnecting(phone, info.rawAuthenticationToken)

        override fun onConnectionResult(phone: String, result: ConnectionResolution) =
            if (result.status.isSuccess) events.onConnected(phone) else events.onClosed(phone)

        override fun onDisconnected(phone: String) = events.onClosed(phone)
    }

    private fun unavailable(events: SwapLink.Events, e: Exception) {
        Log.w(TAG, "Nearby is not available: ${e.message}")
        events.onUnavailable()
    }

    companion object {
        private const val TAG = "NearbySwapLink"
        private const val SERVICE = "com.kudari.app.swap"
        private val STRATEGY = Strategy.P2P_POINT_TO_POINT

        /** What Android wants the driver to allow before phones can find each other. */
        fun permissions(sdk: Int = Build.VERSION.SDK_INT): List<String> = buildList {
            if (sdk >= Build.VERSION_CODES.S) {
                add(Manifest.permission.BLUETOOTH_ADVERTISE)
                add(Manifest.permission.BLUETOOTH_CONNECT)
                add(Manifest.permission.BLUETOOTH_SCAN)
            }
            if (sdk >= Build.VERSION_CODES.TIRAMISU) {
                add(Manifest.permission.NEARBY_WIFI_DEVICES)
            } else {
                add(Manifest.permission.ACCESS_COARSE_LOCATION)
                add(Manifest.permission.ACCESS_FINE_LOCATION)
            }
        }
    }
}
