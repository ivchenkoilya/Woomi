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
    var privateProfile by mutableStateOf(true)
    var page by mutableStateOf(Page.HOME)
    var importBook by mutableStateOf(false)
    var confirm by mutableStateOf("")
    var expected by mutableStateOf("")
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

    fun add(host: String = "", id: String = "", title: String = "") {
        expected = host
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
        if (page != Page.ADD) add()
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
                                val buf = ByteArray(65537)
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
        val host = expected
        viewModelScope.launch {
            val ok =
                withContext(Dispatchers.IO) {
                    runCatching { v.save(data, label, id, host) }.isSuccess
                }
            saving = false
            if (ok) {
                conf = ""
                show(Page.HOME)
                msg("Профиль сохранён", "Profile saved")
            } else
                msg(
                    "Неверный профиль WireGuard, сервер или ключ. Правила приложений настрой отдельно.",
                    "Check WireGuard keys, endpoint and addresses. Set per-app rules separately.",
                )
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
        if (i.action == Intent.ACTION_VIEW) vm.openUri = i.data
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

    private val gate = TapGate()
    fun toggle() {
        if (!gate.accept(SystemClock.elapsedRealtime()) || vm.confirm.isNotBlank()) return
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
        if (v.selected() == null) {
            if (!BuildConfig.PERSONAL || v.list().isNotEmpty() || v.set("subs").isNotEmpty()) {
                vm.show(Page.NODES)
                return
            }
            // Never fall back to third-party relays when a personal profile exists.
            v.put("selected","pool-auto")
            v.put("best",false)
            vm.confirm="consent"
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
            v.selected()?.shared != true && Build.VERSION.SDK_INT >= 33 &&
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
