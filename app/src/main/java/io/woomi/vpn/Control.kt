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

class Control : VpnService() {
    private val worker = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private val scope = CoroutineScope(SupervisorJob() + worker)
    private val backend = lazy { GoBackend(applicationContext) }
    private val engine by backend
    private var running: Job? = null
    private var proof: Deferred<Proof?>? = null
    private var window = ProbeWindow(0,0,0)
    private var lastPhase = Phase.OFF
    private var began = 0L
    private var hadPeer = false
    @Volatile private var expected = false
    private var tunnel: Tunnel = newTunnel()

    private fun newTunnel(): Tunnel =
        object : Tunnel {
            override fun getName() = "Woomi"

            override fun onStateChange(newState: Tunnel.State) {
                val owner = this
                if (newState == Tunnel.State.DOWN && !expected)
                    scope.launch {
                        // A delayed DOWN from the old service must never end its successor.
                        if (owner === activeTunnel() && engine.getState(activeTunnel()) == Tunnel.State.DOWN)
                            finish("revoked")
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
        val op = i?.action?.takeUnless { it == SERVICE_INTERFACE } ?: "on"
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
            val replacing = op == "restart" && backend.isInitialized() &&
                engine.getState(tunnel) == Tunnel.State.UP
            val oldNetwork = if (replacing) vpnNetwork() else null
            running?.cancel()
            proof?.cancel()
            if (replacing) publish(state.value.copy(phase=Phase.STOPPING, ip="", time=null))
            shutdownTunnel()
            if (replacing) tunnel = newTunnel()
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
                        if (replacing) {
                            // GoBackend stops its Android service asynchronously. Allow its
                            // destruction and the old TUN removal before starting a new one.
                            publish(Live(Phase.STARTING), true)
                            delay(650)
                            if (oldNetwork != null) {
                                for (attempt in 1..25) {
                                    if (cm.getNetworkCapabilities(oldNetwork) == null) break
                                    delay(100)
                                }
                            }
                        }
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
                        if(!v.validLease(p.id))return@launch finish("expired")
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
        if (physical().isEmpty()) return false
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
        val dns = conf.`interface`.dnsServers.toSet()
        var path = physical().toSet()
        var net: Network? = null
        samples.value = emptyList()
        while (currentCoroutineContext().isActive) {
            if(!v.validLease(p.id)) return finish("expired")
            if (engine.getState(tunnel) != Tunnel.State.UP) {
                finish("revoked")
                return
            }
            val tick = SystemClock.elapsedRealtime()
            val networks = physical().toSet()
            if (networks.isEmpty() && v.yes("retry",true)) {
                proof?.cancel();proof=null;net=null;good=0;next=0
                s=s.copy(phase=Phase.LOST,time=null,ip="",down=0,up=0)
                publish(s);delay(1800);continue
            }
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
            if (p.partial && hs > 0 && rx > 0 && tx > 0 && !hadPeer) {
                hadPeer = true
                began = tick
            }
            val check = proof
            if (check != null && check.isCompleted) {
                val result = check.await()
                proof = null
                if (result != null && current != null &&
                    window.accepts(rx,tx,tick,cm.routeOk(current,dns)) &&
                    verified(hs,System.currentTimeMillis(),rx,true,true)) {
                    if (!hadPeer) { hadPeer=true; began=tick }
                    good = tick
                    s = s.copy(ip = result.ip.ifEmpty { s.ip }, time = result.ms)
                    if (v.yes("history", true)) v.put("rtt" + p.id, result.ms)
                    next = tick + 30000
                } else {
                    good = 0
                    s=s.copy(ip="",time=null)
                    next = tick + 4000
                }
            }
            if (current != null && !p.partial && proof == null && tick >= next) {
                window = ProbeWindow(rx,tx,tick)
                proof = scope.async(Dispatchers.IO) { cm.verify(current,dns) }
            }
            val phase =
                when {
                    verified(
                        hs,
                        System.currentTimeMillis(),
                        rx,
                        current != null && cm.routeOk(current,dns),
                        good > 0 && tick - good < 48000,
                    ) -> Phase.ONLINE
                    p.partial &&
                        hs > 0 &&
                        current != null &&
                        System.currentTimeMillis() - hs in 0..180000 -> Phase.LIMITED
                    !hadPeer && tick - now < 26000 -> Phase.CHECKING
                    else -> Phase.LOST
                }
            if (phase == Phase.LOST && (!v.yes("retry", true) || !hadPeer && tick-now>65000)) {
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
                    since = if (hadPeer) began else 0L,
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
        val dns = setOf(android.net.InetAddresses.parseNumericAddress("10.116.0.1"))
        val sequence = if(vault.yes("retry",true)) attempts + attempts + attempts else attempts.take(1)
        for((indexInSequence,node) in sequence.withIndex()) {
            if(indexInSequence>0) delay(1250L*minOf(indexInSequence,5))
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
            var vpn: Network? = null
            var path=physical().toSet()
            while(currentCoroutineContext().isActive){
                if(physical().isEmpty() && vault.yes("retry",true)) {
                    proof?.cancel(); proof=null; confirmed=false; next=0L
                    publish(s.copy(phase=Phase.LOST,ip="",time=null,down=0,up=0))
                    delay(2000); continue
                }
                if(!eligible() && !isAlwaysOn && !isLockdownEnabled) return finish("network")
                val now=SystemClock.elapsedRealtime()
                val current=physical().toSet()
                val net=vpnNetwork()
                if(path!=current || net!=vpn){
                    vpn=net
                    path=current
                    proof?.cancel();proof=null;next=0L;confirmed=false
                    s=s.copy(time=null,ip="")
                }
                val result=proof
                if(result!=null && result.isCompleted){
                    val test=result.await()
                    proof=null
                    confirmed=test!=null && net!=null && window.accepts(Relay.bytes(true),Relay.bytes(false),now,cm.routeOk(net,dns))
                    if(confirmed && test!=null){
                        s=s.copy(ip=test.ip.ifEmpty{s.ip},time=test.ms)
                        if(!hadPeer){hadPeer=true;began=now}
                        failures=0;next=now+30000
                    }else{s=s.copy(ip="",time=null);failures++;next=now+1000}
                }
                if(net==null || !cm.routeOk(net,dns) || now-next>18000L) confirmed=false
                if(now>=next && proof==null){
                    if(net!=null) {
                        window=ProbeWindow(Relay.bytes(true),Relay.bytes(false),now)
                        proof=scope.async(Dispatchers.IO){ cm.verify(net,dns) }
                    } else { failures++;next=now+2000 }
                }
                val rx=totalRx+Relay.bytes(true)
                val tx=totalTx+Relay.bytes(false)
                s=s.copy(phase=when{confirmed->Phase.ONLINE;failures>0 || hadPeer->Phase.LOST;else->Phase.CHECKING},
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
                    vault.selected()?.title(vault).orEmpty(),s.time ?: -1,s.id,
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
        samples.value=emptyList()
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
