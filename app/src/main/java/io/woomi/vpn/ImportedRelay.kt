package io.woomi.vpn

import android.net.VpnService

object Relay {
    init { System.loadLibrary("relay") }
    external fun bind(service: VpnService?)
    external fun start(fd: Int, info: String): Int
    external fun stop()
    external fun bytes(incoming: Boolean): Long
}

class Node(val ip:String, val port:Int, val method:String, private val password:String, val protocol:String) {
    fun args() = "$ip:$port|$method|$password"
}

internal fun numericNode(addr:String,method:String,password:String, protocol:String=""):Node {
    val host=addr.substringBefore(':')
    val nums=host.split('.').map { piece -> piece.toInt().also { n-> require(n in 0..255 && n.toString()==piece) } }
    require(nums.size==4)
    val (a,b,c)=nums
    require(a in 1..223 && a !in setOf(10,127) &&
        !(a==100 && b in 64..127) && !(a==169 && b==254) && !(a==172 && b in 16..31) &&
        !(a==192 && b in setOf(0,88,168)) && !(a==198 && (b in 18..19 || b==51 && c==100)) &&
        !(a==203 && b==0 && c==113) && host!="168.63.129.16")
    val port = addr.substringAfter(':').toInt()
    require(port in 1..65535)
    return Node(host,port,method,password,protocol)
}
