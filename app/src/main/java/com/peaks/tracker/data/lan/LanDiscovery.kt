package com.peaks.tracker.data.lan

import android.content.Context
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.nio.charset.Charset

/**
 * UDP broadcast discovery for PeaksTracker LAN tools (walkie + file share).
 * Packet: PEAKS_DISC|name|ip|walkiePort|filePort
 */
class LanDiscovery(
    private val context: Context,
    private val scope: CoroutineScope
) {
    private val _peers = MutableStateFlow<List<LanPeer>>(emptyList())
    val peers: StateFlow<List<LanPeer>> = _peers.asStateFlow()

    private val _running = MutableStateFlow(false)
    val running: StateFlow<Boolean> = _running.asStateFlow()

    private val _localIp = MutableStateFlow<String?>(null)
    val localIp: StateFlow<String?> = _localIp.asStateFlow()

    private var listenJob: Job? = null
    private var announceJob: Job? = null
    private var socket: DatagramSocket? = null

    private val myName = LanUtils.deviceDisplayName(context)

    fun start() {
        if (_running.value) return
        _running.value = true
        _localIp.value = LanUtils.localIpv4(context)

        listenJob = scope.launch(Dispatchers.IO) {
            try {
                val s = DatagramSocket(null).apply {
                    reuseAddress = true
                    broadcast = true
                    bind(InetSocketAddress(LanUtils.DISCOVERY_PORT))
                    soTimeout = 1500
                }
                socket = s
                val buf = ByteArray(512)
                while (isActive && _running.value) {
                    try {
                        val packet = DatagramPacket(buf, buf.size)
                        s.receive(packet)
                        val text = String(packet.data, 0, packet.length, Charset.forName("UTF-8"))
                        handlePacket(text, packet.address?.hostAddress)
                    } catch (_: Exception) {
                        // timeout ok
                    }
                    // Drop stale peers
                    val now = System.currentTimeMillis()
                    _peers.update { list ->
                        list.filter { now - it.lastSeenMs < 12_000L }
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "discovery listen failed", e)
            } finally {
                try {
                    socket?.close()
                } catch (_: Exception) {
                }
                socket = null
            }
        }

        announceJob = scope.launch(Dispatchers.IO) {
            while (isActive && _running.value) {
                announceOnce()
                delay(2500)
            }
        }
    }

    fun stop() {
        _running.value = false
        announceJob?.cancel()
        listenJob?.cancel()
        try {
            socket?.close()
        } catch (_: Exception) {
        }
        socket = null
        _peers.value = emptyList()
    }

    private fun handlePacket(text: String, fromIp: String?) {
        if (!text.startsWith(LanUtils.DISCOVERY_PREFIX)) return
        val parts = text.removePrefix(LanUtils.DISCOVERY_PREFIX).split("|")
        if (parts.size < 4) return
        val name = parts[0].ifBlank { "Peer" }
        val ip = parts[1].ifBlank { fromIp ?: return }
        val walkie = parts[2].toIntOrNull() ?: LanUtils.WALKIE_PORT
        val file = parts[3].toIntOrNull() ?: LanUtils.FILE_SHARE_PORT

        val self = _localIp.value
        if (self != null && ip == self) return

        val peer = LanPeer(
            name = name,
            ip = ip,
            walkiePort = walkie,
            filePort = file,
            lastSeenMs = System.currentTimeMillis()
        )
        _peers.update { list ->
            val without = list.filterNot { it.ip == peer.ip }
            (without + peer).sortedBy { it.name }
        }
    }

    private suspend fun announceOnce() = withContext(Dispatchers.IO) {
        val ip = LanUtils.localIpv4(context)
        _localIp.value = ip
        if (ip == null) return@withContext
        val msg = "${LanUtils.DISCOVERY_PREFIX}$myName|$ip|${LanUtils.WALKIE_PORT}|${LanUtils.FILE_SHARE_PORT}"
        val data = msg.toByteArray(Charset.forName("UTF-8"))
        try {
            DatagramSocket().use { s ->
                s.broadcast = true
                for (bcast in LanUtils.broadcastAddresses()) {
                    try {
                        val addr = InetAddress.getByName(bcast)
                        s.send(DatagramPacket(data, data.size, addr, LanUtils.DISCOVERY_PORT))
                    } catch (_: Exception) {
                    }
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "announce failed: ${e.message}")
        }
    }

    companion object {
        private const val TAG = "LanDiscovery"
    }
}
