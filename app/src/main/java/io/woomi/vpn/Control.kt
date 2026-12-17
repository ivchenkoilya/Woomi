package io.woomi.vpn

import android.app.*
import android.content.*
import android.net.*
import android.net.wifi.WifiManager
import android.os.*
import com.wireguard.android.backend.*
import java.net.*
import java.util.concurrent.Executors
import javax.net.ssl.HttpsURLConnection
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

class Woomi : Application() {
    val vault by lazy { Vault(this) }

    override fun onCreate() {
        super.onCreate()
        GoBackend.setAlwaysOnCallback { runCatching { command("on") } }
    }
}

val Context.vault
    get() = (applicationContext as Woomi).vault
val Context.cm
    get() = getSystemService(ConnectivityManager::class.java)!!
val state = MutableStateFlow(Live())
val samples = MutableStateFlow<List<Pair<Long, Long>>>(emptyList())

fun Context.command(op: String, pause: Int = 0) {
    val intent = Intent(this, Control::class.java).setAction(op).putExtra("minutes", pause)
    if (op == "stop" || op == "pause") startService(intent) else startForegroundService(intent)
}

@Suppress("DEPRECATION")
fun Context.ssid(): String =
    (getSystemService(Context.WIFI_SERVICE) as? WifiManager)
        ?.connectionInfo
        ?.ssid
        ?.trim('"')
        ?.takeUnless { it == "<unknown ssid>" } ?: ""

data class Proof(val ip: String, val ms: Int)

private fun verify(network: Network, lookup: Boolean): Proof? {
    val urls =
        if (lookup)
            listOf("https://api.ipify.org", "https://connectivitycheck.gstatic.com/generate_204")
        else
            listOf(
                "https://connectivitycheck.gstatic.com/generate_204",
                "https://cp.cloudflare.com/generate_204",
            )
    for (url in urls) {
        val result =
            runCatching {
                    val t = SystemClock.elapsedRealtime()
                    val conn =
                        network.openConnection(URL(url), java.net.Proxy.NO_PROXY)
                            as HttpsURLConnection
                    try {
                        conn.connectTimeout = 4000
                        conn.readTimeout = 4000
                        conn.instanceFollowRedirects = false
                        conn.useCaches = false
                        val ip =
                            if (url.contains("ipify")) {
                                check(conn.responseCode == 200)
                                conn.inputStream
                                    .bufferedReader()
                                    .use { it.readText().trim() }
                                    .also { check(android.net.InetAddresses.isNumericAddress(it)) }
                            } else {
                                check(conn.responseCode == 204)
                                ""
                            }
                        Proof(ip, (SystemClock.elapsedRealtime() - t).toInt())
                    } finally {
                        conn.disconnect()
                    }
                }
                .getOrNull()
        if (result != null) return result
    }
    return null
}

class Control : VpnService() {
    private val worker = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private val scope = CoroutineScope(SupervisorJob() + worker)
    private val backend = lazy { GoBackend(applicationContext) }
    private val engine by backend
    private var running: Job? = null
    private var proof: Deferred<Proof?>? = null
    private var lastPhase = Phase.OFF
    private var began = 0L
    private var hadPeer = false
    @Volatile private var expected = false
    private val tunnel =
        object : Tunnel {
            override fun getName() = "Woomi"

            override fun onStateChange(newState: Tunnel.State) {
                if (newState == Tunnel.State.DOWN && !expected)
                    scope.launch {
                        if (engine.getState(activeTunnel()) == Tunnel.State.DOWN) finish("revoked")
                    }
            }
        }

    private fun activeTunnel(): Tunnel = tunnel

    private fun publish(s: Live, force: Boolean = false) {
        state.value = s
        if (force || s.phase != lastPhase) {
            lastPhase = s.phase
            if (s.phase.busy())
                runCatching {
                    getSystemService(NotificationManager::class.java).notify(17, note(s))
                }
            surfaces(s)
        }
    }

    override fun onCreate() {
        super.onCreate()
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel("tunnel", "Woomi VPN", NotificationManager.IMPORTANCE_LOW)
        )
    }

    private var sharedFd: ParcelFileDescriptor? = null
    private var bound = false
    override fun onRevoke() { scope.launch { finish("revoked") } }

    override fun onStartCommand(i: Intent?, flags: Int, startId: Int): Int {
        val op = i?.action ?: "on"
        if (op != "stop" && op != "pause") {
            try {
                startForeground(17, note(Live(Phase.STARTING)))
            } catch (_: Exception) {
                state.value = Live(Phase.FAILED, reason = "permission")
                stopSelf()
                return START_NOT_STICKY
            }
        }
        scope.launch {
            if (op == "stop") {
                finish()
                return@launch
            }
            if (op == "pause" && (state.value.locked || state.value.always)) return@launch
            if (op == "on" && running?.isActive == true) {
                publish(state.value, true)
                return@launch
            }
            running?.cancel()
            proof?.cancel()
            shutdownTunnel()
            val wait = if (op == "pause") i?.getIntExtra("minutes", 0) ?: 0 else 0
            val until =
                when {
                    wait > 0 -> System.currentTimeMillis() + 60000L * wait
                    i == null -> vault.str("until").toLongOrNull() ?: 0
                    else -> 0L
                }
            vault.put("until", until.toString())
            running =
                scope.launch {
                    try {
                        if (until > System.currentTimeMillis()) {
                            publish(Live(Phase.PAUSED, resumeAt = until), true)
                            delay((until - System.currentTimeMillis()).coerceAtLeast(0))
                        }
                        val v = vault
                        if (!v.yes(v.consent())) return@launch finish("permission")
                        val saved = v.selected() ?: return@launch finish("profile")
                        if ((saved.shared || saved.imported) && BuildConfig.PERSONAL) {
                            if (VpnService.prepare(applicationContext)!=null) return@launch finish("permission")
                            while (!eligible()) {
                                publish(Live(Phase.WAITING,id=saved.id))
                                delay(2000)
                            }
                            try { sharedSession(saved) }
                            catch(e:CancellationException){ throw e }
                            catch(e:NoDirectory){finish("directory")}
                            catch(e:UnknownHostException){finish("resolve")}
                            catch(e:Exception){ if(BuildConfig.DEBUG) android.util.Log.e("OrbitTest",e.javaClass.simpleName); finish(if(saved.imported)"provider" else "pool") }
                            return@launch
                        }
                        val p =
                            if (v.yes("best") && !saved.partial) {
                                val profiles = v.list().filter { it.id in v.set("fav") }
                                fastest(
                                    profiles,
                                    profiles
                                        .associate { it.id to v.num("rtt" + it.id, -1) }
                                        .filterValues { it >= 0 },
                                ) ?: saved
                            } else saved
                        if (saved.id != p.id) v.put("selected", p.id)
                        val raw = v.config(p.id)
                        val conf = configured(raw, v, packageName)
                        var failures = 0
                        while (isActive) {
                            if (VpnService.prepare(applicationContext) != null)
                                return@launch finish("permission")
                            if (!eligible()) {
                                publish(Live(Phase.WAITING, id = p.id), true)
                                delay(3000)
                                continue
                            }
                            publish(Live(Phase.STARTING, id = p.id), true)
                            try {
                                engine.setState(tunnel, Tunnel.State.UP, conf)
                            } catch (e: Exception) {
                                if (e is CancellationException) throw e
                                if (failures++ >= 2 || !v.yes("retry", true))
                                    return@launch finish("setup")
                                publish(Live(Phase.LOST, id = p.id, reason = "setup"))
                                delay(3000L * failures)
                                continue
                            }
                            failures = 0
                            monitor(p, conf)
                            shutdownTunnel()
                            delay(600)
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        finish("setup")
                    }
                }
        }
        return if (op == "stop") START_NOT_STICKY else START_STICKY
    }

    @Suppress("DEPRECATION")
    private fun physical() =
        cm.allNetworks.filter { n ->
            val c = cm.getNetworkCapabilities(n)
            c != null &&
                c.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN) &&
                c.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        }

    private fun eligible(): Boolean {
        val wifi =
            physical().any {
                cm.getNetworkCapabilities(it)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ==
                    true
            }
        if (wifi && vault.yes("skipHome") && ssid().isNotBlank() && ssid() in vault.set("trusted"))
            return false
        return when (vault.num("network")) {
            1 -> wifi
            2 ->
                !wifi &&
                    physical().any {
                        cm.getNetworkCapabilities(it)
                            ?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true
                    }
            else -> true
        }
    }

    private fun vpnNetwork(): Network? =
        cm.activeNetwork?.takeIf {
            cm.getNetworkCapabilities(it)?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true
        }

    private suspend fun monitor(p: Profile, conf: com.wireguard.config.Config) {
        val v = vault
        val now = SystemClock.elapsedRealtime()
        var s =
            Live(
                Phase.CHECKING,
                p.id,
                now,
                locked = engine.isLockdownEnabled,
                always = engine.isAlwaysOn,
                dns = conf.`interface`.dnsServers.joinToString { it.hostAddress ?: "" },
                partial = p.partial,
            )
        publish(s)
        var last = now
        var next = 0L
        var good = 0L
        var path = physical().toSet()
        var net: Network? = null
        samples.value = emptyList()
        while (currentCoroutineContext().isActive) {
            if (engine.getState(tunnel) != Tunnel.State.UP) {
                finish("revoked")
                return
            }
            val tick = SystemClock.elapsedRealtime()
            val networks = physical().toSet()
            if (!eligible() && !s.always && !s.locked) {
                publish(s.copy(phase = Phase.WAITING))
                return
            }
            val current = vpnNetwork()
            if (net != current || networks != path) {
                proof?.cancel()
                proof = null
                good = 0
                next = 0
                path = networks
                net = current
                s = s.copy(ip = "", time = null)
            }
            val stats = engine.getStatistics(tunnel)
            val hs =
                stats.peers().maxOfOrNull { stats.peer(it)?.latestHandshakeEpochMillis() ?: 0L }
                    ?: 0L
            val rx = stats.totalRx()
            val tx = stats.totalTx()
            if (hs > 0 && rx > 0 && !hadPeer) {
                hadPeer = true
                began = tick
            }
            val check = proof
            if (check != null && check.isCompleted) {
                val result = check.await()
                proof = null
                if (result != null && hs > 0 && rx > 0) {
                    good = tick
                    s = s.copy(ip = result.ip.ifEmpty { s.ip }, time = result.ms)
                    if (v.yes("history", true)) v.put("rtt" + p.id, result.ms)
                    next = tick + 30000
                } else {
                    good = 0
                    next = tick + 4000
                }
            }
            if (current != null && !p.partial && proof == null && tick >= next) {
                val lookup = s.ip.isEmpty() && v.yes("ip")
                proof = scope.async(Dispatchers.IO) { verify(current, lookup) }
            }
            val phase =
                when {
                    verified(
                        hs,
                        System.currentTimeMillis(),
                        rx,
                        current != null,
                        good > 0 && tick - good < 48000,
                    ) -> Phase.ONLINE
                    p.partial &&
                        hs > 0 &&
                        current != null &&
                        System.currentTimeMillis() - hs in 0..180000 -> Phase.LIMITED
                    tick - now < 18000 -> Phase.CHECKING
                    else -> Phase.LOST
                }
            if (phase == Phase.LOST && !v.yes("retry", true)) {
                finish("timeout")
                return
            }
            s =
                s.copy(
                    phase = phase,
                    rx = rx,
                    tx = tx,
                    hs = hs,
                    down = speed(rx - s.rx, tick - last),
                    up = speed(tx - s.tx, tick - last),
                    since = if (hadPeer) began else now,
                    locked = engine.isLockdownEnabled,
                    always = engine.isAlwaysOn,
                )
            samples.value = (samples.value + (s.down to s.up)).takeLast(60)
            publish(s)
            last = tick
            delay(1000)
        }
    }

    private fun publicTun(): ParcelFileDescriptor {
        val b = Builder().setSession("WOOMI · Public").setMtu(1400)
            .addAddress("10.116.0.2",32).addAddress("fd33:574f:4f4d::2",128)
            .addRoute("0.0.0.0",0).addRoute("::",0).addDnsServer("10.116.0.1")
        val packages = vault.set("apps") - packageName
        when(vault.num("mode")){
            1 -> {
                require(packages.isNotEmpty())
                (packages+packageName).forEach { b.addAllowedApplication(it) }
            }
            2 -> packages.forEach { b.addDisallowedApplication(it) }
        }
        return requireNotNull(b.establish())
    }

    private suspend fun sharedSession(profile:Profile) {
        publish(Live(Phase.STARTING,id=profile.id),true)
        samples.value=emptyList()
        Relay.bind(this)
        bound=true
        val old=publicServers.value
        val want = vault.slot()
        val known = old.getOrNull(want-1)
        val nodes = if(profile.imported)withContext(Dispatchers.IO){
                        val group=vault.subscription(profile.id.substringBeforeLast('-'))
                        listOf(group.keys.first{group.keyId(it)==profile.id}.resolve())
                    }else if(known!=null && withContext(Dispatchers.IO){Relay.start(-1,known.args())>0}) old
                    else findNodes { done,count->
                        publish(Live(Phase.STARTING,id=profile.id,reason="$done/$count"))
                    }
        if(!profile.imported)publicServers.value=nodes
        if(nodes.isEmpty())return finish("pool")
        val first=if(profile.imported)nodes.first() else nodes.getOrNull(want-1)?:nodes.first()
        val attempts=(listOf(first)+nodes).distinctBy{it.ip}
        var totalRx=0L
        var totalTx=0L
        currentCoroutineContext().ensureActive()
        val fd=publicTun()
        sharedFd=fd
        for(node in attempts) {
            currentCoroutineContext().ensureActive()
            check(Relay.start(fd.fd,node.args())==0)
            val index=nodes.indexOf(node)+1
            var s=Live(Phase.CHECKING,id=profile.id,relay=node.ip,protocol=node.protocol,dns="Cloudflare / Google · DoH",
                locked=isLockdownEnabled,always=isAlwaysOn,reason=index.toString(),rx=totalRx,tx=totalTx)
            publish(s,true)
            var last=SystemClock.elapsedRealtime()
            var next=0L
            var confirmed=false
            var failures=0
            var path=physical().toSet()
            while(currentCoroutineContext().isActive){
                if(!eligible() && !isAlwaysOn && !isLockdownEnabled) return finish("network")
                val now=SystemClock.elapsedRealtime()
                val current=physical().toSet()
                if(path!=current){
                    path=current
                    proof?.cancel();proof=null;next=0L;confirmed=false
                    s=s.copy(time=null,ip="")
                }
                val net=vpnNetwork()
                val result=proof
                if(result!=null && result.isCompleted){
                    val test=result.await()
                    proof=null
                    confirmed=test!=null && net!=null && Relay.bytes(true)>0
                    if(confirmed && test!=null){
                        s=s.copy(ip=test.ip.ifEmpty{s.ip},time=test.ms)
                        if(!hadPeer){hadPeer=true;began=now}
                        failures=0;next=now+30000
                    }else{failures++;next=now+1000}
                }
                if(net==null) confirmed=false
                if(now>=next && proof==null){
                    if(net!=null) {
                        val lookup=vault.yes("ip") && s.ip.isBlank()
                        proof=scope.async(Dispatchers.IO){ withTimeoutOrNull(10500){ verify(net,lookup) } }
                    } else { failures++;next=now+2000 }
                }
                val rx=totalRx+Relay.bytes(true)
                val tx=totalTx+Relay.bytes(false)
                s=s.copy(phase=when{confirmed->Phase.ONLINE;failures>0->Phase.LOST;else->Phase.CHECKING},
                    since=if(hadPeer)began else 0L,rx=rx,tx=tx,
                    down=speed(rx-s.rx,now-last),up=speed(tx-s.tx,now-last))
                samples.value=(samples.value+(s.down to s.up)).takeLast(60)
                publish(s)
                last=now
                if(failures>=2 || failures>0 && !vault.yes("retry",true)){
                    proof?.cancel();proof=null
                    totalRx=rx;totalTx=tx
                    break
                }
                delay(1000)
            }
            Relay.stop()
            if(!vault.yes("retry",true))break
        }
        finish(if(profile.imported)"provider" else "path")
    }

    private fun shutdownTunnel() {
        proof?.cancel()
        proof = null
        val s = state.value
        if (hadPeer)
            vault.record(
                Visit(
                    System.currentTimeMillis(),
                    (SystemClock.elapsedRealtime() - began) / 1000,
                    s.rx,
                    s.tx,
                )
            )
        hadPeer = false
        if (bound) {
            Relay.stop()
            sharedFd?.close()
            sharedFd=null
            Relay.bind(null)
            bound=false
        }
        if (!backend.isInitialized()) return
        expected = true
        try {
            engine.setState(tunnel, Tunnel.State.DOWN, null)
        } finally {
            expected = false
        }
    }

    private fun finish(reason: String = "") {
        running?.cancel()
        if(state.value.phase.busy())publish(state.value.copy(phase=Phase.STOPPING))
        runCatching { shutdownTunnel() }
        vault.put("until", "0")
        publish(if (reason.isEmpty()) Live() else Live(phase = Phase.FAILED, reason = reason), true)
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        scope.cancel()
        worker.executor.execute { runCatching { shutdownTunnel() } }
        worker.close()
        super.onDestroy()
    }
}
