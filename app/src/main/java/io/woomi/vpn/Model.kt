package io.woomi.vpn

enum class Phase {
    OFF,
    STARTING,
    CHECKING,
    ONLINE,
    LOST,
    FAILED,
    PAUSED,
    LIMITED,
    WAITING,
    STOPPING,
}

data class Live(
    val phase: Phase = Phase.OFF,
    val id: String = "",
    val since: Long = 0,
    val rx: Long = 0,
    val tx: Long = 0,
    val down: Long = 0,
    val up: Long = 0,
    val hs: Long = 0,
    val ip: String = "",
    val time: Int? = null,
    val locked: Boolean = false,
    val always: Boolean = false,
    val resumeAt: Long = 0,
    val reason: String = "",
    val dns: String = "",
    val partial: Boolean = false,
    val relay: String = "",
    val protocol: String = "WireGuard",
)

data class Location(val code: String, val ru: String, val en: String, val host: String) {
    val flag
        get() = code.map { String(Character.toChars(0x1F1E6 + it.code - 65)) }.joinToString("")
}

val demos =
    listOf("de20", "de220", "fr200", "fr231", "uk205", "uk68").map {
        val name =
            when (it.take(2)) {
                "de" -> Triple("DE", "Германия", "Germany")
                "fr" -> Triple("FR", "Франция", "France")
                else -> Triple("GB", "Великобритания", "United Kingdom")
            }
        Location(name.first, name.second, name.third, "$it.vpnbook.com")
    }
const val BOOK = "https://www.vpnbook.com/freevpn/wireguard-vpn"

data class Profile(
    val id: String,
    val name: String,
    val host: String,
    val added: Long,
    val partial: Boolean,
) {
    val book
        get() = demos.find { it.host.equals(host, true) }
}

data class Visit(val date: Long, val seconds: Long, val down: Long, val up: Long, val server: String = "", val latency: Int = -1, val id: String = "")

fun Phase.busy() = this !in listOf(Phase.OFF, Phase.FAILED)

fun Phase.label(ru: Boolean): String {
    val s =
        when (this) {
            Phase.OFF -> "VPN выключен|VPN off"
            Phase.STARTING -> "Подключение|Connecting"
            Phase.CHECKING -> "Проверка VPN|Checking VPN"
            Phase.ONLINE -> "VPN подключён|VPN on"
            Phase.LOST -> "Восстанавливаем связь|Reconnecting"
            Phase.FAILED -> "Ошибка VPN|VPN error"
            Phase.PAUSED -> "VPN на паузе|Paused"
            Phase.LIMITED -> "Связь с узлом|Peer reached"
            Phase.WAITING -> "Ожидание сети|Waiting"
            Phase.STOPPING -> "Отключение|Stopping"
        }
    return if (ru) s.substringBefore('|') else s.substringAfter('|')
}

fun verified(handshake: Long, now: Long, rx: Long, viaVpn: Boolean, https: Boolean): Boolean =
    handshake > 0 && now - handshake in -5000L..180000L && rx > 0 && viaVpn && https

fun validateTuning(mtu: String, ka: String) =
    (mtu.isBlank() || (mtu.toIntOrNull() ?: -1) in 1280..9000) &&
        (ka.isBlank() || (ka.toIntOrNull() ?: -1) in 0..65535)

fun fastest(list: List<Profile>, latency: Map<String, Int>) =
    list.filter { it.id in latency && !it.partial }.minByOrNull { latency.getValue(it.id) }

fun elapsed(seconds: Long) =
    java.lang.String.format(
        java.util.Locale.ROOT,
        "%02d:%02d:%02d",
        seconds / 3600,
        seconds / 60 % 60,
        seconds % 60,
    )

fun speed(delta: Long, dt: Long) = delta.coerceAtLeast(0) * 1000 / dt.coerceAtLeast(1)

fun bytes(n: Long): String {
    var a = n.toDouble()
    var i = 0
    while (a >= 1024 && i < 4) {
        i++
        a /= 1024
    }
    return java.lang.String.format(
        java.util.Locale.ROOT,
        if (i == 0) "%.0f %s" else "%.1f %s",
        a,
        listOf("B", "KB", "MB", "GB", "TB")[i],
    )
}

// A previous successful connection, a stale handshake or a counter reset cannot satisfy a new probe.
data class ProbeWindow(val rx: Long, val tx: Long, val start: Long) {
    fun accepts(received: Long, sent: Long, now: Long, validPath: Boolean) =
        validPath && received > rx && sent > tx && now - start in 0..26000L
}

fun commitSwipe(on: Boolean, fraction: Float) =
    if (on) fraction <= .40f else fraction >= .60f

class TapGate {
    private var last = -1000L
    fun accept(now: Long): Boolean {
        if (now - last < 500) return false
        last = now
        return true
    }
}
