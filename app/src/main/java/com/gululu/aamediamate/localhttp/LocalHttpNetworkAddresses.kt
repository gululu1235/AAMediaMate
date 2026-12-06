package com.gululu.aamediamate.localhttp

import java.net.Inet4Address
import java.net.NetworkInterface
import java.util.Collections

/** Suggested LAN URLs for the local HTTP service; does not restrict listener access. */
internal object LocalHttpNetworkAddresses {
    data class Candidate(val address: String, val networkInterface: String)

    fun scan(): List<Candidate> =
        Collections.list(NetworkInterface.getNetworkInterfaces()).flatMap { network ->
            if (!network.isUp || network.isLoopback) emptyList()
            else Collections.list(network.inetAddresses).filterIsInstance<Inet4Address>().mapNotNull { ip ->
                val address = ip.hostAddress ?: return@mapNotNull null
                classify(network.name, address, network.isPointToPoint)
            }
        }.distinctBy { it.address }.sortedBy { it.address }

    internal fun classify(name: String, address: String, pointToPoint: Boolean): Candidate? {
        val octets = octets(address) ?: return null
        val lan = !pointToPoint && Regex("^(wlan|ap|swlan|softap|wifi|eth|br).*", RegexOption.IGNORE_CASE).matches(name)
        return if (lan && privateAddress(octets)) Candidate(address, name) else null
    }

    private fun privateAddress(ip: List<Int>) = ip[0] == 10 || (ip[0] == 172 && ip[1] in 16..31) || (ip[0] == 192 && ip[1] == 168)

    private fun octets(value: String): List<Int>? {
        val parts = value.split('.')
        if (parts.size != 4 || parts.any { it.isEmpty() || it.length > 3 || it.any { char -> char !in '0'..'9' } }) return null
        return parts.map { it.toInt() }.takeIf { values -> values.all { it in 0..255 } }
    }
}
