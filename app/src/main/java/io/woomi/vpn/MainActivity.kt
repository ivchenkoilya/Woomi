package io.woomi.vpn

import android.Manifest
import android.app.Application
import android.content.*
import android.content.pm.PackageManager
import android.graphics.*
import android.hardware.biometrics.*
import android.net.*
import android.os.*
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.*
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts.*
import androidx.compose.runtime.*
import androidx.lifecycle.*
import com.google.zxing.*
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import java.io.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

enum class Page {
    HOME,
    NODES,
    ADD,
    SETTINGS,
    APPS,
    DATA,
    PROFILE,
    PRIVACY,
    NETWORK,
    STYLE,
    SAFETY,
    PROBE,
}

class Model(app: Application) : AndroidViewModel(app) {
    val v = app.vault
    var welcoming by mutableStateOf(!v.yes("welcomed") && v.str("id.v1").isBlank() && v.selected()==null)
    var freeJob:Deferred<String>?=null
    var preparing by mutableStateOf(false)
    var ping by mutableStateOf<Int?>(null)
    var measuring by mutableStateOf(false)
    var measured by mutableStateOf(false)
    fun measure(){
        if(measuring || state.value.phase.busy())return
        measuring=true
        viewModelScope.launch {
            try { ping=pingHelsinki();measured=true }
            finally { measuring=false }
        }
    }
    fun prepareFree(force:Boolean=false):Deferred<String>{
        freeJob?.takeIf{it.isActive}?.let{return it}
        return viewModelScope.async { v.ensureFree(force) }.also{freeJob=it}
    }
    var privateProfile by mutableStateOf(true)
    var page by mutableStateOf(Page.HOME)
    var importError by mutableStateOf("")
    var inbound: String? = null
    var confirm by mutableStateOf("")
    var replace by mutableStateOf("")
    var selectedForDelete by mutableStateOf("")
    var name by mutableStateOf("")
    var conf by mutableStateOf("")
    var unlocked by mutableStateOf(!v.yes("lock"))
    var saving by mutableStateOf(false)
    var first = true
    var openUri: Uri? = null
    var pendingToggle = false
    private val stack = mutableListOf<Page>()

    fun show(p: Page) {
        if (p == page) return
        if (page == Page.ADD) conf = ""
        if (p == Page.HOME) stack.clear() else stack.add(page)
        page = p
    }

    fun back() {
        if (page == Page.ADD) conf = ""
        page = stack.removeLastOrNull() ?: Page.HOME
    }

    fun add(id: String = "", title: String = "") {
        importError=""
        replace = id
        name = title
        conf = ""
        show(Page.ADD)
    }

    fun msg(a: String, b: String) =
        Toast.makeText(getApplication(), v.t(a, b), Toast.LENGTH_LONG).show()

    fun read(uri: Uri, qr: Boolean) {
        if (uri.scheme != "content") {
            msg("Недоступный источник", "Invalid source")
            return
        }
        if (saving || state.value.phase.busy()) return
        if (page != Page.ADD) add()
        importError=""
        val resolver = getApplication<Application>().contentResolver
        saving = true
        viewModelScope.launch {
            val result =
                withContext(Dispatchers.IO) {
                    runCatching {
                        if (qr) {
                            val source = ImageDecoder.createSource(resolver, uri)
                            val bitmap =
                                ImageDecoder.decodeBitmap(source) { d, info, _ ->
                                    d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                                    val max = maxOf(info.size.width, info.size.height)
                                    if (max > 2048) d.setTargetSampleSize((max + 2047) / 2048)
                                }
                            val w = bitmap.width
                            val h = bitmap.height
                            val pixels = IntArray(w * h)
                            bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
                            QRCodeReader()
                                .decode(
                                    BinaryBitmap(HybridBinarizer(RGBLuminanceSource(w, h, pixels)))
                                )
                                .text
                        } else
                            resolver.openInputStream(uri)!!.use { input ->
                                val buf = ByteArray(1_500_001)
                                var n = 0
                                while (n < buf.size) {
                                    val k = input.read(buf, n, buf.size - n)
                                    if (k < 1) break
                                    n += k
                                }
                                require(n < buf.size)
                                String(buf, 0, n, Charsets.UTF_8)
                            }
                    }
                }
            if (page == Page.ADD)
                result
                    .onSuccess { conf = it }
                    .onFailure { msg("Не удалось прочитать файл или QR", "Cannot read file or QR") }
            saving = false
        }
    }

    fun save() {
        if (saving || state.value.phase.busy()) return
        saving = true
        val data = conf
        val label = name
        val id = replace
        viewModelScope.launch {
            importError=""
            try {
                val book=withContext(Dispatchers.IO) {
                    val personal=BuildConfig.PERSONAL && id.isEmpty()
                    val raw=unwrapLink(data)
                    val wg=if(personal)wireGuardText(raw) else raw
                    if(wg!=null){
                        v.save(wg,label,id)
                        null
                    }else{
                        val result=try { fetchSubscription(raw) } catch(file:RemoteWireGuard) {
                            ensureActive()
                            v.save(file.config,label,id)
                            return@withContext null
                        }
                        ensureActive()
                        check(!state.value.phase.busy())
                        v.saveBook(result)
                        v.choose(result,result.keys.first())
                        result
                    }
                }
                if(page==Page.ADD) {
                    conf=""
                    if(book!=null && (book.keys.size>1 || book.skipped>0)){
                        back()
                        show(Page.NODES)
                        if(book.skipped>0)msg("Добавлено ${book.keys.size} · пропущено ${book.skipped}",
                            "Imported ${book.keys.size} · skipped ${book.skipped}")
                    } else show(Page.HOME)
                }
            }catch(e:CancellationException){throw e}
            catch(e:Exception){
                importError=if(data.contains("[Interface]",true) || id.isNotEmpty())
                    v.t("Проверь ключи и адрес сервера WireGuard.","Check WireGuard keys and endpoint.")
                else v.errorText(e)
            }finally{saving=false}
        }
    }
}

class MainActivity : ComponentActivity() {
    val vm by viewModels<Model>()
    private val auth =
        registerForActivityResult(StartActivityForResult()) {
            if (it.resultCode == RESULT_OK && VpnService.prepare(this) == null) startVpn()
            else vm.msg("Для подключения нужно разрешение VPN", "VPN permission required")
        }
    private val notify = registerForActivityResult(RequestPermission()) { requestVpn() }
    private val gps = registerForActivityResult(RequestMultiplePermissions()) { trust() }
    private val file =
        registerForActivityResult(OpenDocument()) { it?.let { u -> vm.read(u, false) } }
    private val qr = registerForActivityResult(GetContent()) { it?.let { u -> vm.read(u, true) } }
    private var prompting = false
    private var picker = false
    private var networkCallback: ConnectivityManager.NetworkCallback? = null

    fun select(q: Boolean) {
        picker = true
        if (q) qr.launch("image/*") else file.launch(arrayOf("*/*"))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        if (savedInstanceState == null) receive(intent)
        setContent { Screens(this, vm) }
    }

    private fun receive(i: Intent) {
        if (i.action == "toggle" && i.getStringExtra("token") == toggleToken(this))
            vm.pendingToggle = true
        if(vm.saving)return
        if(i.action==Intent.ACTION_VIEW && i.data?.scheme=="content")vm.openUri=i.data
        if(BuildConfig.PERSONAL){
            val shared=when(i.action){
                Intent.ACTION_VIEW -> i.dataString?.takeIf{i.data?.scheme in setOf("vless","vmess","ss","trojan","hysteria2","hy2","wg","wireguard","woomi")}
                Intent.ACTION_SEND -> i.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()
                else -> null
            }
            // Never fetch, select or connect from an external intent without a user action.
            vm.inbound=shared?.takeIf{it.length in 1..1_500_000}
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        receive(intent)
    }

    override fun onResume() {
        super.onResume()
        picker = false
        if (!vm.unlocked) unlock() else resumeIntent()
        networkCallback?.let { runCatching { cm.unregisterNetworkCallback(it) } }
        if (vault.yes("autoNetwork")) {
            val cb =
                object : ConnectivityManager.NetworkCallback() {
                    override fun onAvailable(network: Network) {
                        runOnUiThread {
                            if (
                                vm.unlocked &&
                                    vault.yes(vault.consent()) &&
                                    vault.yes("autoNetwork") &&
                                    vm.page == Page.HOME &&
                                    !state.value.phase.busy() &&
                                    vault.selected() != null &&
                                    VpnService.prepare(this@MainActivity) == null
                            )
                                startVpn()
                        }
                    }
                }
            networkCallback = cb
            cm.registerNetworkCallback(
                NetworkRequest.Builder()
                    .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                    .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
                    .build(),
                cb,
            )
        }
    }

    private fun resumeIntent() {
        val first = vm.first
        vm.first = false
        when {
            vm.inbound != null -> {
                val text=vm.inbound.orEmpty()
                vm.inbound=null
                vm.pendingToggle=false
                if(state.value.phase.busy())vm.msg("Сначала отключи VPN","Disconnect VPN first")
                else{ vm.add();vm.conf=text }
            }
            vm.openUri != null -> {
                vm.read(vm.openUri!!, false)
                vm.openUri = null
                vm.pendingToggle = false
            }
            vm.pendingToggle -> {
                vm.pendingToggle = false
                toggle()
            }
            first && vault.yes("boot") && vault.selected() != null && !state.value.phase.busy() ->
                connect()
        }
    }

    override fun onStop() {
        pendingFree?.cancel()
        vm.preparing=false
        super.onStop()
        if (!isChangingConfigurations && !picker && vault.yes("lock")) vm.unlocked = false
    }

    override fun onDestroy() {
        networkCallback?.let { runCatching { cm.unregisterNetworkCallback(it) } }
        super.onDestroy()
    }

    fun unlock(change: Boolean = false) {
        if (prompting) return
        prompting = true
        val types =
            BiometricManager.Authenticators.BIOMETRIC_STRONG or
                BiometricManager.Authenticators.DEVICE_CREDENTIAL
        BiometricPrompt.Builder(this)
            .setTitle("WOOMI VPN")
            .setAllowedAuthenticators(types)
            .build()
            .authenticate(
                CancellationSignal(),
                mainExecutor,
                object : BiometricPrompt.AuthenticationCallback() {
                    override fun onAuthenticationSucceeded(
                        r: BiometricPrompt.AuthenticationResult
                    ) {
                        prompting = false
                        vm.unlocked = true
                        if (change) vault.put("lock", !vault.yes("lock")) else resumeIntent()
                    }

                    override fun onAuthenticationError(code: Int, err: CharSequence) {
                        prompting = false
                        Toast.makeText(this@MainActivity, err, Toast.LENGTH_SHORT).show()
                    }
                },
            )
    }

    fun trust() {
        if (
            checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) !=
                PackageManager.PERMISSION_GRANTED
        ) {
            vm.msg(
                "Для SSID нужна точная геопозиция",
                "Precise location is needed to read the SSID",
            )
            return
        }
        val s = ssid()
        if (s.isEmpty()) vm.msg("Включи Wi-Fi и геолокацию", "Enable Wi-Fi and location")
        else vault.put("trusted", vault.set("trusted") + s)
    }

    fun askTrust() =
        gps.launch(
            arrayOf(
                Manifest.permission.ACCESS_COARSE_LOCATION,
                Manifest.permission.ACCESS_FINE_LOCATION,
            )
        )

    private var pendingFree:Job?=null
    private val gate = TapGate()
    fun toggle() {
        if (!gate.accept(SystemClock.elapsedRealtime()) || vm.confirm.isNotBlank()) return
        if(vm.preparing){ pendingFree?.cancel();vm.preparing=false;return }
        when {
            state.value.phase == Phase.PAUSED -> command("restart")
            state.value.phase==Phase.STOPPING -> Unit
            state.value.phase in listOf(Phase.STARTING,Phase.WAITING,Phase.CHECKING,Phase.LOST) -> command("stop")
            state.value.phase.busy() -> command("stop")
            else -> connect()
        }
    }

    fun connect() {
        val v = vault
        if(v.selected()==null && v.signedIn()){v.put("best",false);v.put("selected",FREE_ID)}
        if(v.selected()?.id==FREE_ID && (!v.freeReady() || state.value.reason=="handshake")){
            if(vm.preparing)return
            vm.preparing=true
            pendingFree=lifecycleScope.launch {
                val result=try{vm.prepareFree(state.value.reason=="handshake").await()}finally{vm.preparing=false}
                if(vm.page!=Page.HOME || !lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))return@launch
                if(result=="ready" && v.selected()?.id==FREE_ID && v.freeReady())continueConnect()
                else when(result){
                    "session" -> vm.show(Page.PROFILE)
                    "limit" -> vm.msg("Лимит устройств. Выйди из WOOMI на другом телефоне","Sign out on your other phone first")
                    "full" -> vm.msg("Сервер заполнен","Server is full")
                    "pending" -> vm.msg("Сервер ещё не подтвердил ключ. Повтори подключение","Device key pending. Retry shortly")
                    else -> vm.msg("Сервер WOOMI не отвечает. Попробуй позже","WOOMI server unavailable. Try again later")
                }
            }
            return
        }
        continueConnect()
    }
    private fun continueConnect(){
        val v=vault
        if (v.selected() == null) {
            vm.show(Page.NODES)
            return
        }
        if (v.num("mode") == 1 && v.set("apps").isEmpty()) {
            vm.msg("Выбери приложения", "Select apps")
            vm.show(Page.APPS)
            return
        }
        if (!v.yes(v.consent())) {
            vm.confirm = "consent"
            return
        }
        if (
            Build.VERSION.SDK_INT >= 33 &&
                !v.yes("asked") &&
                checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
                    PackageManager.PERMISSION_GRANTED
        ) {
            v.put("asked", true)
            notify.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else requestVpn()
    }

    private fun requestVpn() {
        val i = VpnService.prepare(this)
        if (i != null) auth.launch(i) else startVpn()
    }

    private fun startVpn() {
        if (!vault.yes(vault.consent()) || vault.selected() == null) return
        runCatching { command("on") }
            .onFailure { vm.msg("Не удалось запустить VPN", "Could not start VPN") }
    }
}
