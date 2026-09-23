package com.gululu.aamediamate.tesla

import java.net.Inet4Address
import java.net.NetworkInterface
import java.util.Collections

/** Offline address candidates inspired by Castla's interface discovery (see TESLA_SUPPORT_PLAN.md). */
internal object TeslaNetworkAddresses {
    data class Candidate(val address: String, val networkInterface: String, val compatibility: Boolean)

    fun scan(compatibility: Boolean): List<Candidate> =
        Collections.list(NetworkInterface.getNetworkInterfaces()).flatMap { network ->
            if (!network.isUp || network.isLoopback) emptyList()
            else Collections.list(network.inetAddresses).filterIsInstance<Inet4Address>().mapNotNull { ip ->
                val address = ip.hostAddress ?: return@mapNotNull null
                classify(network.name, address, network.isPointToPoint, compatibility)
            }
        }.distinctBy { it.address }.sortedWith(compareByDescending<Candidate> { it.compatibility }.thenBy { it.address })

    internal fun classify(name: String, address: String, pointToPoint: Boolean, compatibility: Boolean): Candidate? {
        val octets = octets(address) ?: return null
        val lan = !pointToPoint && Regex("^(wlan|ap|swlan|softap|wifi|eth|br).*", RegexOption.IGNORE_CASE).matches(name)
        if (lan && privateAddress(octets)) return Candidate(address, name, false)
        if (!compatibility) return null
        // Never manufacture an IP, bind a public IP, or advertise another VPN's interface.
        val mobile = Regex("^(v4-|clat|rmnet|ccmni|pdp|wwan|wlan|ap|swlan|softap|wifi|eth|br).*", RegexOption.IGNORE_CASE).matches(name)
        val shared = octets[0] == 100 && octets[1] in 64..127
        val clat = address == "192.0.0.8"
        return if (mobile && (shared || clat)) Candidate(address, name, true) else null
    }

    /** Extra interfaces accept local clients only, never public carrier-side requests. */
    internal fun localPeer(address: String, listener: String): Boolean {
        val octets = octets(address.removePrefix("::ffff:")) ?: return false
        return address == listener || octets[0] == 127 || privateAddress(octets)
    }

    private fun privateAddress(ip: List<Int>) = ip[0] == 10 || (ip[0] == 172 && ip[1] in 16..31) || (ip[0] == 192 && ip[1] == 168)

    private fun octets(value: String): List<Int>? {
        val parts = value.split('.')
        if (parts.size != 4 || parts.any { it.isEmpty() || it.length > 3 || it.any { char -> char !in '0'..'9' } }) return null
        return parts.map { it.toInt() }.takeIf { values -> values.all { it in 0..255 } }
    }
}
