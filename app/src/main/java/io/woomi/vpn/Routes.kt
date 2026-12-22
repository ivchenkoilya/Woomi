package io.woomi.vpn

import com.wireguard.config.*
import java.net.*

val dnsOptions =
    listOf(
        "",
        "1.1.1.1, 1.0.0.1",
        "9.9.9.9, 149.112.112.112",
        "8.8.8.8, 8.8.4.4",
        "94.140.14.14, 94.140.15.15",
    )

fun dnsIPs(s: String) =
    if (s.isBlank()) emptyList()
    else s.split(',').map { InetAddresses.parse(it.trim()) }.also { require(it.size <= 4) }

// Split IPv4 default into a minimal complement of RFC 1918 ranges.
fun publicRoutes(): List<String> {
    val privateNets =
        listOf(0x0a000000L..0x0affffffL, 0xac100000L..0xac1fffffL, 0xc0a80000L..0xc0a8ffffL)
    val result = mutableListOf<String>()
    fun visit(base: Long, mask: Int) {
        val size = 1L shl (32 - mask)
        if (privateNets.any { base in it && base + size - 1 in it }) return
        if (privateNets.none { it.first < base + size && it.last >= base }) {
            result.add(
                (3 downTo 0).joinToString(".") { ((base shr (it * 8)) and 255).toString() } +
                    "/$mask"
            )
        } else {
            visit(base, mask + 1)
            visit(base + size / 2, mask + 1)
        }
    }
    visit(0, 0)
    return result
}

fun configured(c: Config, v: Vault, pkg: String): Config {
    val i = c.`interface`
    val b = Interface.Builder().setKeyPair(i.keyPair).addAddresses(i.addresses)
    i.listenPort.ifPresent { b.setListenPort(it) }
    val dns = dnsIPs(v.str("dns")).ifEmpty { i.dnsServers.toList() }
    val complete = full(c)
    if (complete && dns.isEmpty()) b.addDnsServer(InetAddresses.parse("1.1.1.1"))
    else b.addDnsServers(dns)
    if (v.str("dns").isEmpty()) b.addDnsSearchDomains(i.dnsSearchDomains)
    val own = c.peers.singleOrNull()?.endpoint?.orElse(null)?.host == HELSINKI
    val mtu = v.str("mtu").toIntOrNull() ?: if(own)1280 else i.mtu.orElse(0)
    if (mtu > 0) b.setMtu(mtu)
    val apps = v.set("apps") - pkg
    when (v.num("mode")) {
        1 -> {
            require(apps.isNotEmpty())
            b.includeApplications(apps + pkg)
        }
        2 -> b.excludeApplications(apps)
    }
    val iface = b.build()
    val result = Config.Builder().setInterface(iface)
    val hasV6 =
        c.peers.any { peer -> peer.allowedIps.any { it.address is Inet6Address && it.mask == 0 } }
    c.peers.forEach { p ->
        val peer = Peer.Builder().setPublicKey(p.publicKey).setEndpoint(p.endpoint.get())
        p.preSharedKey.ifPresent { peer.setPreSharedKey(it) }
        peer.setPersistentKeepalive(v.str("ka").toIntOrNull() ?: p.persistentKeepalive.orElse(0))
        val default = p.allowedIps.any { it.address is Inet4Address && it.mask == 0 }
        if (default && v.yes("lan")) {
            require(c.peers.size == 1)
            peer.addAllowedIps(p.allowedIps.filter { it.address is Inet6Address })
            publicRoutes().forEach { peer.addAllowedIp(InetNetwork.parse(it)) }
            iface.dnsServers.filterIsInstance<Inet4Address>().forEach {
                peer.addAllowedIp(InetNetwork.parse(it.hostAddress!! + "/32"))
            }
        } else peer.addAllowedIps(p.allowedIps)
        // Capture IPv6 on full IPv4 profiles, even if the exit cannot forward IPv6.
        if (default && !hasV6) peer.addAllowedIp(InetNetwork.parse("::/0"))
        result.addPeer(peer.build())
    }
    return result.build()
}
