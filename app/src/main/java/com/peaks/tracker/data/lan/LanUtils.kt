package com.peaks.tracker.data.lan

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.os.Build
import java.net.Inet4Address
import java.net.NetworkInterface
import java.nio.ByteBuffer
import java.nio.ByteOrder

object LanUtils {

    const val DISCOVERY_PORT = 38471
    const val WALKIE_PORT = 38472
    const val FILE_SHARE_PORT = 38473

    const val MAGIC = "PEAKS"
    const val DISCOVERY_PREFIX = "PEAKS_DISC|"

    fun deviceDisplayName(context: Context): String {
        val model = Build.MODEL?.take(18) ?: "Phone"
        return "Peaks-$model"
    }

    /** Best-effort IPv4 on Wi‑Fi / hotspot / ethernet. */
    fun localIpv4(context: Context): String? {
        // 1) Active network from ConnectivityManager
        try {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val network = cm.activeNetwork
            if (network != null) {
                val lp: LinkProperties? = cm.getLinkProperties(network)
                lp?.linkAddresses?.forEach { la ->
                    val addr = la.address
                    if (addr is Inet4Address && !addr.isLoopbackAddress) {
                        return addr.hostAddress
                    }
                }
            }
        } catch (_: Exception) {
        }

        // 2) WifiManager ip (legacy, often works on hotspot client)
        try {
            val wifi = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
            @Suppress("DEPRECATION")
            val ip = wifi.connectionInfo?.ipAddress ?: 0
            if (ip != 0) {
                val bytes = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(ip).array()
                return java.net.InetAddress.getByAddress(bytes).hostAddress
            }
        } catch (_: Exception) {
        }

        // 3) Enumerate interfaces
        try {
            val interfaces = NetworkInterface.getNetworkInterfaces() ?: return null
            for (nif in interfaces) {
                if (!nif.isUp || nif.isLoopback) continue
                val addrs = nif.inetAddresses
                while (addrs.hasMoreElements()) {
                    val a = addrs.nextElement()
                    if (a is Inet4Address && !a.isLoopbackAddress) {
                        return a.hostAddress
                    }
                }
            }
        } catch (_: Exception) {
        }
        return null
    }

    fun isOnLocalNetwork(context: Context): Boolean {
        return try {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val network = cm.activeNetwork ?: return localIpv4(context) != null
            val caps = cm.getNetworkCapabilities(network) ?: return false
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) ||
                localIpv4(context) != null
        } catch (_: Exception) {
            localIpv4(context) != null
        }
    }

    fun broadcastAddresses(): List<String> {
        val list = mutableListOf("255.255.255.255")
        try {
            val interfaces = NetworkInterface.getNetworkInterfaces() ?: return list
            for (nif in interfaces) {
                if (!nif.isUp || nif.isLoopback) continue
                for (ifaceAddr in nif.interfaceAddresses) {
                    val b = ifaceAddr.broadcast ?: continue
                    if (b is Inet4Address) {
                        b.hostAddress?.let { list += it }
                    }
                }
            }
        } catch (_: Exception) {
        }
        return list.distinct()
    }
}

data class LanPeer(
    val name: String,
    val ip: String,
    val walkiePort: Int = LanUtils.WALKIE_PORT,
    val filePort: Int = LanUtils.FILE_SHARE_PORT,
    val lastSeenMs: Long = System.currentTimeMillis()
) {
    val id: String get() = "$ip:$walkiePort"
}
