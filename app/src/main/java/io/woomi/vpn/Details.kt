package io.woomi.vpn

import android.content.*
import android.content.pm.ApplicationInfo
import android.provider.Settings
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.res.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.*
import androidx.compose.ui.unit.*
import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.compose.*
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.*

@Composable
fun Details(page: Page, s: Live, rev: Int) {
    val a = LocalHost.current
    val m = a.vm
    val v = m.v
    val enabled = !s.phase.busy()
    val title =
        when (page) {
            Page.NODES -> t("Серверы", "Servers")
            Page.ADD -> t("Импорт", "Import")
            Page.SETTINGS -> t("Настройки", "Settings")
            Page.APPS -> t("Приложения", "Applications")
            Page.DATA -> t("Статистика", "Statistics")
            Page.PROFILE -> "WOOMI ID"
            Page.PRIVACY -> t("Ваши данные", "Your data")
            Page.NETWORK -> t("Подключение", "Connection")
            Page.STYLE -> t("Оформление", "Appearance")
            Page.SAFETY -> t("Защита", "Protection")
            else -> "WOOMI VPN"
        }
    val tab=page==Page.APPS || page==Page.DATA
    Column(Modifier.fillMaxSize(),horizontalAlignment=Alignment.CenterHorizontally) {
        if(tab)OrbitTitle(title)
        else Row(
            Modifier.widthIn(max=660.dp).fillMaxWidth().padding(16.dp,10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CircleIcon(Icons.AutoMirrored.Rounded.ArrowBack, t("Назад", "Back")) { m.back() }
            Spacer(Modifier.width(14.dp))
            Fit(title,26,Modifier.weight(1f),min=16)
            if (page == Page.NODES && enabled)
                CircleIcon(Icons.Rounded.Add, t("Добавить", "Add")) { m.add() }
        }
        Box(Modifier.weight(1f).widthIn(max=660.dp).fillMaxWidth().padding(horizontal=16.dp)){
        key(page) {
            if (page == Page.APPS) {
                Routing(enabled)
            } else
                Column(
                    Modifier.fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(9.dp),
                ) {
                    if (!enabled && page in listOf(Page.ADD, Page.NODES, Page.NETWORK))
                        Info(
                            t(
                                "Для изменения профиля отключи VPN.",
                                "Disconnect before editing profiles.",
                            )
                        )
                    when (page) {
                        Page.NODES -> Nodes(enabled)
                        Page.ADD -> Add(enabled)
                        Page.DATA -> Data(s)
                        Page.SETTINGS -> {
                            Section(t("Аккаунт","Account"))
                            Cell("WOOMI ID",t("Тариф, устройства и входы","Plan, devices and logins"),Icons.Rounded.PersonOutline){m.show(Page.PROFILE)}
                            Section(t("Подключение","Connection"))
                            Cell(
                                t("Серверы", "Servers"),
                                v.selected()?.title(v) ?: t("Выбрать сервер","Choose server"),
                                Icons.Rounded.Public,
                            ) {
                                m.show(Page.NODES)
                            }
                            Cell(
                                t("Раздельное туннелирование", "Split tunneling"),
                                t("Маршрутизация приложений", "Per-app routing"),
                                Icons.Rounded.Apps,
                            ) {
                                m.show(Page.APPS)
                            }
                            Cell(
                                t("Подключение", "Connection"),
                                "Wi-Fi, DNS, MTU, Keepalive",
                                Icons.Rounded.Wifi,
                            ) {
                                m.show(Page.NETWORK)
                            }
                            Cell(
                                t("Защита", "Protection"),
                                "Always-on VPN · Kill Switch",
                                Icons.Rounded.Lock,
                            ) {
                                m.show(Page.SAFETY)
                            }
                            Cell(
                                t("Оформление и звук", "Appearance & sound"),
                                t("Тема, эффекты, язык", "Theme, effects, language"),
                                Icons.Rounded.Palette,
                            ) {
                                m.show(Page.STYLE)
                            }
                            Cell(
                                t("Ваши данные", "Your data"),
                                t("Конфиденциальность и история", "Privacy and history"),
                                Icons.Rounded.ManageAccounts,
                            ) {
                                m.show(Page.PRIVACY)
                            }
                            Cell(t("Статистика", "Statistics"), icon = Icons.Rounded.Insights) {
                                m.show(Page.DATA)
                            }
                            Section(t("Поддержка","Support"))
                            Cell(t("Диагностика","Diagnostics"),s.phase.label(v.ru)+" · "+s.protocol){m.show(Page.DATA)}
                            Cell(t("Частые вопросы","FAQ")){a.url("$SITE/#faq")}
                            Cell(t("Обратная связь","Contact support")){a.url("https://github.com/ivchenkoilya/Woomi/issues")}
                            Cell(t("Код и лицензии","Source and licenses")){a.url("https://github.com/ivchenkoilya/Woomi/blob/main/LICENSES.md")}
                            Info("WOOMI VPN   ·   2.0.2   /   ALIVE EDITION")
                        }
                        Page.PROFILE -> {
                            Account()
                            Cell(
                                t("Мои подписки", "My subscriptions"),
                                if (BuildConfig.PERSONAL)
                                    t("Добавление и управление", "Add and manage")
                                else t("Собственные конфигурации", "Your configurations"),
                            ){m.show(Page.NODES)}
                            Cell(t("Мои серверы", "My servers"), end = (v.list().size+v.set("subs").size).toString()) {
                                m.show(Page.NODES)
                            }
                            Cell(t("Конфиденциальность", "Privacy")) { m.show(Page.PRIVACY) }
                            Cell(t("Исходный код и лицензии", "Source & licenses")) {
                                a.url("https://github.com/ivchenkoilya/Woomi")
                            }
                            Info("2.0.2   ·   ALIVE EDITION")
                        }
                        Page.NETWORK -> Network(enabled)
                        Page.SAFETY -> {
                            Cell(
                                "Always-on VPN",
                                if (s.phase.busy() && s.hs > 0) yesNo(s.always)
                                else t("Проверить в Android", "Check in Android"),
                            )
                            Cell(
                                "Kill Switch",
                                if (s.phase.busy() && s.hs > 0) yesNo(s.locked)
                                else t("Проверить в Android", "Check in Android"),
                            )
                            Info(
                                t(
                                    "Открой шестерёнку рядом с WOOMI в системных настройках. Включи «Постоянная VPN» и «Блокировать соединения без VPN». При блокировке исключённые приложения могут потерять интернет. Пауза и доверенные сети могут конфликтовать с постоянной VPN.",
                                    "Open the gear next to WOOMI. Enable Always-on VPN and Block connections without VPN. Excluded apps may lose internet access. Pause and trusted networks can conflict with Always-on.",
                                )
                            )
                            Action(t("Настройки VPN Android", "Android VPN settings")) {
                                runCatching {
                                        a.startActivity(Intent(Settings.ACTION_VPN_SETTINGS))
                                    }
                                    .onFailure { a.startActivity(Intent(Settings.ACTION_SETTINGS)) }
                            }
                            Cell(
                                t("Блокировка приложения", "App lock"),
                                t(
                                    "Биометрия или код устройства",
                                    "Biometrics or device credential",
                                ),
                                checked = v.yes("lock"),
                            ) {
                                a.unlock(true)
                            }
                            Info(
                                t(
                                    "Блокировка защищает интерфейс. Настройки Android и управление из уведомления остаются доступны.",
                                    "Locks the interface. Android settings and notification actions remain available.",
                                )
                            )
                        }
                        Page.STYLE -> {
                            Section(t("Язык", "Language"))
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                listOf("ru" to "Русский", "en" to "English").forEach { (key, title)
                                    ->
                                    FilterChip(
                                        v.ru == (key == "ru"),
                                        {
                                            v.put("lang", key)
                                            a.surfaces(s)
                                        },
                                        { Text(title) },
                                    )
                                }
                            }
                            Section(t("Тема", "Theme"))
                            Choices(
                                listOf(
                                    t("Как в системе", "System"),
                                    t("Рассвет", "Dawn"),
                                    t("Орбита", "Orbit"),
                                    "AMOLED Black",
                                ),
                                "theme",2,
                            )
                            Section(t("Частицы и анимации", "Particles & motion"))
                            Choices(
                                listOf(
                                    t("Выключены", "Off"),
                                    t("Экономия батареи", "Battery saver"),
                                    t("Стандарт", "Standard"),
                                    t("Максимум", "High"),
                                ),
                                "fx",
                                2,
                            )
                            Toggle(t("Персонаж Вуми","Show Woomi"),"mascot",true)
                            Toggle(t("Динамический фон","Dynamic sky"),"sky",true)
                            Section(t("Интенсивность движения","Motion intensity")+" · "+v.num("motion",100)+"%")
                            Slider(v.num("motion",100)/100f,{v.put("motion",(it*100).toInt())},steps=9)
                            Toggle(t("Наклон телефона", "Tilt"), "tilt", true)
                            Toggle(t("Вибрация", "Haptic feedback"), "haptic", true)
                            Toggle(t("Звуки Woomi", "Woomi sounds"), "sound", true)
                            if (v.yes("sound", true)) {
                                Section(
                                    t("Громкость", "Volume") + "   " + v.num("volume", 40) + "%"
                                )
                                val sounds = LocalSounds.current
                                Slider(
                                    v.num("volume", 40) / 100f,
                                    { v.put("volume", (100 * it).toInt()) },
                                    onValueChangeFinished = { sounds.play(4) },
                                )
                            }
                        }
                        Page.PRIVACY -> {
                            Toggle(t("Запретить снимки экрана", "Block screenshots"),"blockShots",false,t("Поля с ключами всегда защищены","Key dialogs are always protected"))
                            Info(
                                t(
                                    "Ключи профилей зашифрованы с помощью Android Keystore. Имя, адрес узла, доверенные сети и настройки хранятся на устройстве. Загруженные .conf и исходные QR-файлы удаляй из загрузок самостоятельно.",
                                    "Profile keys are encrypted with Android Keystore. Names, endpoints, trusted networks and settings remain on this device. Remove original .conf and QR files from Downloads separately.",
                                )
                            )
                            Toggle(
                                t("История сеансов", "Session history"),
                                "history",
                                true,
                                t(
                                    "До 60 сеансов без адресов сайтов",
                                    "Up to 60 sessions, no browsing data",
                                ),
                            ) {
                                if (!it) {
                                    v.put("best", false)
                                    clearHistory(v)
                                }
                            }
                            Toggle(t("Скрывать IP", "Hide IP"), "hide", true)
                            Info(
                                t(
                                    "Проверки интернета идут через VPN к Google или Cloudflare. Их операторы видят адрес выхода. Адрес выхода проверяется через api.ipify.org. Политика провайдера действует независимо от настроек WOOMI.",
                                    "HTTPS checks reach Google or Cloudflare through the VPN and expose its exit address to them. Exit IP checks use api.ipify.org. Your VPN provider sets its own logging policy.",
                                )
                            )
                            if (BuildConfig.PERSONAL)
                                Cell(
                                    "VPNBook",
                                    t(
                                        "IP и время входа · удаление раз в неделю",
                                        "IP and time logged · weekly deletion",
                                    ),
                                ) {
                                    a.url("https://www.vpnbook.com/contact")
                                }
                            Cell(t("Очистить историю", "Clear history")) { clearHistory(v) }
                            Cell(t("Удалить все данные", "Erase local data"), enabled = enabled) {
                                m.confirm = "wipe"
                            }
                        }
                        else -> Unit
                    }
                }
        }
        }
        if(tab)OrbitNav(page)
    }
}

fun clearHistory(v: Vault) {
    v.put("visits", "[]")
    v.list().forEach { v.put("rtt" + it.id, -1) }
}

@Composable fun yesNo(b: Boolean) = if (b) t("Включено", "On") else t("Выключено", "Off")

@Composable
fun Nodes(enabled: Boolean) {
    LocalRevision.current
    val a = LocalHost.current
    val m = a.vm
    val v = m.v
    var q by remember { mutableStateOf("") }
    var order by remember { mutableIntStateOf(0) }
    val recent=v.visits().map{it.id}.distinct()
    val profiles = v.list().sortedBy{recent.indexOf(it.id).let{i->if(i<0)Int.MAX_VALUE else i}}
    val fav = v.set("fav")
    val times = profiles.associate { it.id to v.num("rtt" + it.id, -1) }.filterValues { it >= 0 }
    val best = fastest(profiles, times)
    val filtered = profiles.filter { it.title(v).contains(q, true) || it.host.contains(q, true) }
    val sorted =
        when (order) {
            1 -> filtered.sortedBy { times[it.id] ?: Int.MAX_VALUE }
            2 -> filtered.filter { it.id in fav }
            else -> filtered
        }
    val hasBooks=v.set("subs").isNotEmpty()
    val publicAuto=BuildConfig.PERSONAL && !hasBooks && profiles.isEmpty()
    if(BuildConfig.PERSONAL && hasBooks){
        Subscriptions(enabled,q){q=it}
    } else {
        if(publicAuto || profiles.isNotEmpty()){
            ServerBanner(enabled,when {
                publicAuto->t("По скорости соединения","By connection speed")
                best!=null->t("Самый быстрый сервер","Fastest measured")
                else->t("Свой сервер","Your profile")
            }){
                if(publicAuto){v.put("selected","pool-auto");v.put("best",false)}
                else {
                    val target=best ?: profiles.first()
                    v.put("selected",target.id)
                    v.put("best",best!=null)
                }
                m.show(Page.HOME)
            }
        }
        FindField(q,t("Страна или город","Country or city")){q=it}
        if(BuildConfig.PERSONAL)Subscriptions(enabled,q){q=it}
    }
    if (BuildConfig.PERSONAL) {
        var opt by remember{mutableStateOf(false)}
        Cell(t("Публичные узлы","Public relays"),t("Серверы сообщества","Community servers"),Icons.Rounded.Public){opt=!opt}
        if(opt){
        val servers by publicServers.collectAsStateWithLifecycle()
        val live by state.collectAsStateWithLifecycle()
        val color=if(fg==Ink) Color(0xFF7346B7) else Color(0xFFBFA8FF)
        fun selectSlot(i:Int){
            v.put("best",false)
            v.put("selected",if(i==0)"pool-auto" else "pool-$i")
            m.show(Page.HOME)
            a.connect()
        }
        Column(Modifier.fillMaxWidth().clip(rounded(27))
            .background(Brush.linearGradient(listOf(Color(0xFF463177),Color(0xFF261F47))))
            .border(1.dp,color.copy(.22f),rounded(27)).padding(19.dp)){
            Row(verticalAlignment=Alignment.CenterVertically){
                Icon(Icons.Rounded.Bolt,null,tint=Color(0xFFFFA06B),modifier=Modifier.size(28.dp))
                Text(t("Автовыбор","Automatic"),color=Color.White,fontFamily=Heavy,fontWeight=FontWeight.Black,fontSize=23.sp)
            }
            Spacer(Modifier.height(6.dp))
            Text(t("Вуми проверит связь и выберет доступный сервер. Никаких файлов и паролей.",
                "Woomi checks the connection and picks a working relay. No files or passwords."),
                color=Color(0xFFDCD5F4),fontSize=14.sp,lineHeight=20.sp)
            Spacer(Modifier.height(15.dp))
            Button({selectSlot(0)},enabled=enabled,shape=rounded(18),modifier=Modifier.fillMaxWidth().heightIn(min=51.dp),
                colors=ButtonDefaults.buttonColors(containerColor=Color(0xFFFF935C),contentColor=Ink)){
                Text(t("Найти и подключить","Find and connect"),fontFamily=Heavy,fontSize=17.sp,fontWeight=FontWeight.Black)
            }
        }
        Section(t("Публичные серверы","Public servers"))
        if(servers.isEmpty()) Info(t("Здесь появятся до пяти серверов, которые ответили из твоей сети.","Up to five relays that respond on your network will appear here."))
        servers.forEachIndexed { index,node ->
            if(!("${v.poolName(index+1)} ${node.ip} ${node.protocol}").contains(q,true))return@forEachIndexed
            Cell(v.poolName(index+1),node.protocol+"  ·  "+node.ip+"  ·  "+node.ms+" ms",
                if(live.relay==node.ip || !live.phase.busy() && v.selected()?.shared==true && v.slot()==index+1)
                    Icons.Rounded.CheckCircle else Icons.Rounded.Public,
                end=if(live.relay==node.ip && live.phase==Phase.ONLINE)t("Активен","Active")else "",
                enabled=enabled){selectSlot(index+1)}
        }
        Info(t("Операторы узлов могут сохранять данные о соединениях.",
            "Relay operators may log connections."))
        }
        if(profiles.isNotEmpty())Section("WireGuard")
    }

    if (profiles.isNotEmpty()) {
        Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(t("Недавние", "Recent"), "HTTPS", t("Избранное", "Favorites")).forEachIndexed {
                i,
                label ->
                FilterChip(order == i, { order = i }, { Text(label) })
            }
        }
        if (best != null)
            Cell(
                t("Быстрый выбор", "Fastest tested"),
                best.title(v) + " · " + times[best.id] + " ms",
                Icons.Rounded.Bolt,
                enabled = enabled,
            ) {
                v.put("best", false)
                v.put("selected", best.id)
                m.show(Page.HOME)
            }
        sorted.forEach { p ->
            val selected = p.id == v.str("selected")
            Cell(
                p.title(v),
                "WireGuard · "+p.host + if (p.partial) t(" · Отдельные сети", " · Subnets") else "",
                if (selected) Icons.Rounded.CheckCircle else Icons.Rounded.Public,
                end = times[p.id]?.let { "$it ms" } ?: "",
                enabled = enabled,
            ) {
                v.put("best", false)
                v.put("selected", p.id)
                m.show(Page.HOME)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton({ v.put("fav", if (p.id in fav) fav - p.id else fav + p.id) }) {
                    Icon(
                        if (p.id in fav) Icons.Rounded.Star else Icons.Rounded.StarOutline,
                        t("Избранное", "Favorite"),
                        tint = accent,
                    )
                }
                TextButton({ m.add(p.book?.host ?: "", p.id, p.name) }, enabled = enabled) {
                    Text(t("Заменить", "Replace"))
                }
                Spacer(Modifier.weight(1f))
                if (p.book != null)
                    Text(t("7 дней с выдачи", "7 days from issue"), fontSize = 12.sp, color = soft)
                IconButton(
                    {
                        m.selectedForDelete = p.id
                        m.confirm = "remove"
                    },
                    enabled = enabled,
                ) {
                    Icon(Icons.Rounded.DeleteOutline, t("Удалить", "Delete"))
                }
            }
        }
        if (times.isNotEmpty())
            Info(
                t(
                    "Время последнего HTTPS-ответа через VPN. Не ICMP-пинг.",
                    "Last HTTPS response via VPN, not ICMP latency.",
                )
            )
    }
    if(!BuildConfig.PERSONAL)Action(t("Импорт WireGuard", "Import WireGuard"), enabled) { m.add() }
    ManagedServers(enabled,q)

}

@Composable
fun Field(value: String, label: String, number: Boolean = false, update: (String) -> Unit) {
    OutlinedTextField(
        value,
        update,
        modifier = Modifier.fillMaxWidth(),
        singleLine = true,
        label = { Text(label) },
        shape = rounded(17),
        keyboardOptions =
            KeyboardOptions(keyboardType = if (number) KeyboardType.Number else KeyboardType.Text),
    )
}

@Composable
fun Add(enabled: Boolean) {
    val a = LocalHost.current
    val m = a.vm
    val v = m.v
    if (m.expected.isNotBlank()) {
        Section(m.expected)
        Info(
            t(
                "На сайте выбери указанный сервер и порт, подтверди условия и нажми Generate Configuration. Скачай .conf и открой его здесь. Один профиль на устройство.",
                "Choose this server and port, accept the terms and select Generate Configuration on the website. Download the .conf, then open it here. One device per profile.",
            )
        )
        Action(t("Получить профиль VPNBook ↗", "Get VPNBook profile ↗")) { a.url(BOOK) }
    }
    val general=BuildConfig.PERSONAL && m.expected.isBlank() && m.replace.isBlank()
    val ready=enabled && !m.saving
    if(general){
        Section(t("Сервер или подписка","Server or subscription"))
        var reveal by remember{mutableStateOf(false)}
        if(m.conf.length<=8192){
            OutlinedTextField(m.conf,{if(it.length<=1_500_000){m.conf=it;m.importError=""}},
                modifier=Modifier.fillMaxWidth(),enabled=ready,shape=rounded(19),minLines=2,maxLines=4,
                keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Password,autoCorrectEnabled=false),
                visualTransformation=if(reveal)VisualTransformation.None else PasswordVisualTransformation(),
                placeholder={Text(t("Ссылка или конфигурация","URL or configuration"))},
                trailingIcon={IconButton({reveal=!reveal}){
                    Icon(if(reveal)Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                        if(reveal)t("Скрыть","Hide") else t("Показать","Show"))
                }})
        }else Cell(t("Файл загружен","File loaded"),icon=Icons.Rounded.Description,enabled=ready){m.conf=""}
        Info("HTTPS · VLESS · VMess · Trojan · Shadowsocks · Hysteria 2 · WireGuard")
    }
    Cell(t("Вставить из буфера", "Paste clipboard"), icon = Icons.Rounded.ContentPaste,enabled=ready) {
        val text = a.getSystemService(ClipboardManager::class.java).primaryClip?.getItemAt(0)?.text
        if (text != null && text.length in 1..1_500_000){m.conf=text.toString();m.importError=""}
        else m.msg("Нет подходящего текста", "No usable text")
    }
    Cell(if(general)t("Открыть файл","Open file") else t("Открыть файл .conf","Open .conf file"),
        if(general)"WireGuard · JSON · YAML · TXT" else "",Icons.Rounded.FileOpen,enabled=ready) { a.select(false) }
    Cell(t("QR-код из изображения", "QR from image"), icon = Icons.Rounded.QrCode,enabled=ready) { a.select(true) }
    if(m.importError.isNotEmpty())Text(m.importError,color=MaterialTheme.colorScheme.error)
    if(m.saving)LinearProgressIndicator(modifier=Modifier.fillMaxWidth())
    if(general){
        if(m.conf.isNotBlank() && !m.saving){
            val input=remember(m.conf){runCatching{unwrapLink(m.conf)}.getOrDefault("")}
            val source=remember(input){runCatching{java.net.URI(input).takeIf{it.scheme.equals("https",true)}?.host}.getOrNull()}
            if(source!=null)Info(t("Загрузить с ","Load from ")+source)
            if(input.contains("[Interface]",true)||input.startsWith("wg://")||input.startsWith("wireguard://"))
                Field(m.name,t("Имя (необязательно)","Name (optional)")){m.name=it.take(40)}
            Action(t("Импортировать","Import"),ready){m.save()}
        }
        return
    }
    Field(m.name, t("Имя (необязательно)", "Name (optional)")) { m.name = it.take(40) }
    if (m.conf.isNotBlank()) {
        val check by
            produceState<Pair<String, Boolean>?>(null, m.conf) {
                value =
                    withContext(Dispatchers.Default) {
                        runCatching {
                                val c = parseWG(m.conf)
                                c.peers.first().endpoint.get().host to full(c)
                            }
                            .getOrNull()
                    }
            }
        val parsed = check
        if (parsed != null) {
            Cell(
                parsed.first,
                if (parsed.second) t("Маршрут по умолчанию IPv4", "Default IPv4 route")
                else
                    t(
                        "Только сети AllowedIPs. Остальной трафик может идти напрямую.",
                        "AllowedIPs only. Other traffic may bypass this VPN.",
                    ),
                Icons.Rounded.Key,
            )
            if (m.expected.isNotBlank() && m.expected != parsed.first)
                Info(
                    t(
                        "Сервер не совпадает. Для профиля с IP вместо имени используй общий импорт.",
                        "Server mismatch. Use general import if the profile specifies an IP.",
                    )
                )
            Action(
                t("Сохранить профиль", "Save profile"),
                enabled && !m.saving && (m.expected.isEmpty() || m.expected == parsed.first),
            ) {
                m.save()
            }
        } else
            Info(
                t(
                    "Проверь формат WireGuard и ключи. Поля IncludedApplications и ExcludedApplications задаются отдельно.",
                    "Check WireGuard format and keys. Configure included and excluded apps separately.",
                )
            )
    }
    Info(
        t(
            "Загружай конфигурации только из доверенного источника. Приватный ключ не нужно отправлять в чат.",
            "Only use trusted profiles. Never send private keys in chat.",
        )
    )
    if (m.expected.isBlank())
        TextButton({ a.url("https://protonvpn.com/support/wireguard-configurations") }) {
            Text(t("Как получить профиль Proton VPN ↗", "Proton VPN instructions ↗"))
        }
}

data class Installed(val pkg: String, val label: String, val system: Boolean)

@Composable
fun Routing(enabled: Boolean) {
    LocalRevision.current
    val a = LocalHost.current
    val v = a.vault
    val pm = a.packageManager
    var query by remember { mutableStateOf("") }
    val apps by
        produceState<List<Installed>?>(null) {
            value =
                withContext(Dispatchers.IO) {
                    pm.queryIntentActivities(
                            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER),
                            0,
                        )
                        .map { it.activityInfo.applicationInfo }
                        .distinctBy { it.packageName }
                        .filter { it.packageName != a.packageName }
                        .map {
                            Installed(
                                it.packageName,
                                it.loadLabel(pm).toString(),
                                it.flags and (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0,
                            )
                        }
                        .sortedBy { it.label.lowercase() }
                }
        }
    val chosen = v.set("apps")
    val systemPackages=remember(apps){apps.orEmpty().filter { it.system }.map { it.pkg }.toSet()}
    val systemCount=systemPackages.count { it in chosen }
    val allSystem=systemPackages.isNotEmpty() && systemCount==systemPackages.size
    val filtered =
        apps.orEmpty().filter {
                (it.label.contains(query, true) || it.pkg.contains(query, true))
        }
    LazyColumn(verticalArrangement = Arrangement.spacedBy(7.dp)) {
        item {
            Choices(
                listOf(
                    t("Все через VPN", "All via VPN"),
                    t("Только выбранные", "Only selected"),
                    t("Кроме выбранных", "Exclude selected"),
                ),
                "mode",
                enabled = enabled,
            )
        }
        item {
            Info(
                if (!enabled) t("Для изменений отключи VPN", "Disconnect to edit")
                else
                    t(
                        "Выбери приложения из меню запуска.",
                        "Choose apps from your launcher.",
                    )
            )
        }
        if (v.num("mode") != 0) {
            item { FindField(query, t("Найти приложение", "Search apps")) { query = it } }
            item {
                Cell(t("Системные приложения", "System apps"),
                    if(v.num("mode")==1)t("Через VPN","Via VPN") else t("В обход VPN","Bypass VPN"),
                    end="$systemCount / ${systemPackages.size}",checked=allSystem,
                    enabled=enabled && systemPackages.isNotEmpty()) {
                    v.put("apps",if(allSystem)chosen-systemPackages else chosen+systemPackages)
                }
            }
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(t("Выбрано ", "Selected ") + chosen.size, Modifier.weight(1f))
                    TextButton(
                        { v.put("apps", chosen + filtered.map { it.pkg }) },
                        enabled = enabled,
                    ) {
                        Text(t("Все", "All"))
                    }
                    TextButton({ v.put("apps", emptySet<String>()) }, enabled = enabled) {
                        Text(t("Сброс", "Reset"))
                    }
                }
            }
            if (apps == null) item { CircularProgressIndicator() }
            items(filtered, key = { it.pkg }) { app ->
                val active = app.pkg in chosen
                val art by
                    produceState<ImageBitmap?>(null, app.pkg) {
                        value =
                            withContext(Dispatchers.IO) {
                                runCatching {
                                        pm.getApplicationIcon(app.pkg)
                                            .toBitmap(96, 96)
                                            .asImageBitmap()
                                    }
                                    .getOrNull()
                            }
                    }
                Row(
                    Modifier.fillMaxWidth()
                        .clip(rounded(17))
                        .background(panel)
                        .clickable(enabled) {
                            v.put("apps", if (active) chosen - app.pkg else chosen + app.pkg)
                        }
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    art?.let { Image(it, null, Modifier.size(34.dp)) }
                    Text(app.label, Modifier.weight(1f))
                    Checkbox(active, null, enabled = enabled)
                }
            }
        }
    }
}

@Composable
fun Network(enabled: Boolean) {
    LocalRevision.current
    val a = LocalHost.current
    val m = a.vm
    val v = m.v
    Cell(t("Протокол профиля","Profile protocol"),
        if(v.selected()?.imported==true)v.str("subProtocol") else if(v.selected()?.shared==true)"Auto" else "WireGuard",
        enabled=enabled){m.show(Page.NODES)}
    Toggle(
        t("Автовыбор из избранных", "Auto-pick a favorite"),
        "best",
        sub =
            t(
                "При запуске выбирает избранный интернет-профиль с минимальным измеренным временем HTTPS. Нужна история.",
                "At startup use the favorite full profile with the fastest recorded HTTPS check. Requires history.",
            ),
        enabled = enabled,
    )
    Toggle(t("При открытии WOOMI", "Connect on launch"), "boot", enabled = enabled)
    Toggle(
        t("Автоматически при смене сети", "Start on network change"),
        "autoNetwork",
        sub =
            t(
                "Пока приложение в памяти, после выдачи VPN-разрешения. Для постоянной работы включи Always-on.",
                "While in memory, after granting consent. Use Always-on for persistent connections.",
            ),
        enabled = enabled,
    )
    Toggle(t("Повторять при потере связи", "Retry when offline"), "retry", true, enabled = enabled)
    Choices(
        listOf(t("Любая сеть", "Any network"), "Wi-Fi", t("Мобильная сеть", "Mobile data")),
        "network",
        enabled = enabled,
    )
    Toggle(t("Пропускать доверенные Wi-Fi", "Skip trusted Wi-Fi"), "skipHome", enabled = enabled)
    if (v.yes("skipHome")) {
        Info(
            t(
                "Для чтения имени сети нужен доступ к точной геопозиции. Если имя неизвестно, исключение не применяется. Одинаковые имена Wi-Fi не подтверждают подлинность сети.",
                "SSID needs precise location permission. Unknown names are not trusted. Identical SSIDs do not establish network identity.",
            )
        )
        Cell(t("Доверять текущей сети", "Trust current Wi-Fi"), enabled = enabled) { a.askTrust() }
        v.set("trusted").forEach {
            Cell(it, t("Убрать", "Remove"), enabled = enabled) {
                v.put("trusted", v.set("trusted") - it)
            }
        }
    }
    Toggle(
        t("Доступ к локальной сети", "Local network access"),
        "lan",
        sub =
            t(
                "Исключить частные IPv4-подсети для одного узла. DNS остаётся в туннеле.",
                "Exclude private IPv4 ranges on one-peer internet profiles. Keep DNS routed.",
            ),
        enabled = enabled,
    )
    Section("DNS")
    var dns by remember { mutableStateOf(v.str("dns")) }
    var custom by remember { mutableStateOf(dns !in dnsOptions) }
    val labels =
        listOf(
            t("Из профиля или Cloudflare", "Profile or Cloudflare"),
            "Cloudflare",
            "Quad9",
            "Google",
            "AdGuard DNS",
            t("Свой DNS", "Custom DNS"),
        )
    labels.forEachIndexed { i, label ->
        Row(
            Modifier.fillMaxWidth()
                .clip(rounded(15))
                .background(panel)
                .clickable(enabled) {
                    custom = i == 5
                    if (!custom) dns = dnsOptions[i] else dns = ""
                }
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RadioButton(if (custom) i == 5 else dnsOptions.indexOf(dns) == i, null)
            Text("   " + label)
        }
    }
    if (custom) Field(dns, t("IP через запятую", "Comma-separated IPs")) { dns = it.take(180) }
    Info(
        t(
            "При полном туннеле без DNS используется 1.1.1.1. Для частных маршрутов используй DNS из их диапазона. Системный Private DNS может иметь приоритет.",
            "Full profiles without DNS use 1.1.1.1. For private routes use an in-range DNS. Android Private DNS may override this.",
        )
    )
    var mtu by remember { mutableStateOf(v.str("mtu")) }
    var ka by remember { mutableStateOf(v.str("ka")) }
    Section(t("Пустое поле оставляет настройки профиля", "Blank keeps profile defaults"))
    Field(mtu, "MTU · 1280–9000", true) { mtu = it.take(4) }
    Field(ka, "Keepalive · 0–65535 s", true) { ka = it.take(5) }
    Action(t("Сохранить DNS, MTU и Keepalive", "Save DNS, MTU and Keepalive"), enabled) {
        if (
            !validateTuning(mtu, ka) ||
                (custom && dns.isBlank()) ||
                runCatching { dnsIPs(dns) }.isFailure
        )
            m.msg("Проверь адреса и диапазоны", "Check addresses and ranges")
        else {
            v.put("dns", dns)
            v.put("mtu", mtu)
            v.put("ka", ka)
            m.back()
        }
    }
}

@Composable
fun Data(s: Live) {
    LocalRevision.current
    val a = LocalHost.current
    val v = a.vault
    val list by samples.collectAsStateWithLifecycle()
    val fmt = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT)
    val up = Color(0xFF9953E7)
    Analytics(v.visits())
    if (s.phase.busy() && s.phase != Phase.PAUSED) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("↓ " + bytes(s.down) + "/s", color = accent, fontWeight = FontWeight.Bold)
            Text(
                "↑ " + bytes(s.up) + "/s",
                color = if (fg == Ink) Color(0xFF603296) else Color(0xFFDAB2FF),
                fontWeight = FontWeight.Bold,
            )
        }
        if(list.size>=2)LivePlot(list)
        Cell(
            s.protocol,
            "↓ " + bytes(s.rx) + "    ↑ " + bytes(s.tx),
            end =
                if (s.since > 0)
                    elapsed((android.os.SystemClock.elapsedRealtime() - s.since) / 1000)
                else "",
        )
        if(s.relay.isBlank()) Cell(
            t("Последнее рукопожатие", "Last handshake"),
            if (s.hs > 0) fmt.format(Date(s.hs)) else "—",
        )
        Cell(
            t("Внешний IP", "Exit IP"),
            if (v.yes("hide", true)) "••••••" else s.ip.ifEmpty { "—" },
        )
        Cell("DNS", s.dns.ifEmpty { "—" }, end = s.time?.let { "HTTPS $it ms" } ?: "")
        if (!s.always && !s.locked && s.phase == Phase.ONLINE) {
            Section(t("Пауза · трафик пойдёт напрямую", "Pause · traffic will go direct"))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                listOf(5, 15, 30, 60).forEach { n ->
                    TextButton({ a.command("pause", n) }) { Text("$n " + t("мин", "min")) }
                }
            }
        }
        Action(t("Переподключиться", "Reconnect")) { a.command("restart") }
    }
}
