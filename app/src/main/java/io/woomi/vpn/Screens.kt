package io.woomi.vpn

import android.content.*
import android.net.Uri
import android.os.SystemClock
import android.view.HapticFeedbackConstants
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.LinearEasing
import kotlin.math.*
import androidx.compose.foundation.gestures.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.*
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.*
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.*
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.*
import kotlinx.coroutines.delay

val Heavy = FontFamily(Font(R.font.nunito, FontWeight.Black))
val Orange = Color(0xFFFF783D)
val Ink = Color(0xFF171411)
val Paper = Color(0xFFFFF6ED)
val LocalModel = staticCompositionLocalOf<Model> { error("Model") }
val LocalHost = staticCompositionLocalOf<MainActivity> { error("Host") }
val fg: Color
    @Composable get() = MaterialTheme.colorScheme.onBackground
val panel: Color
    @Composable get() = MaterialTheme.colorScheme.surface
val accent: Color
    @Composable get() = MaterialTheme.colorScheme.primary
val soft: Color
    @Composable get() = fg.copy(.69f)

@Composable
fun t(ru: String, en: String): String {
    LocalRevision.current
    return LocalModel.current.v.t(ru, en)
}

@Composable fun rounded(p: Int) = RoundedCornerShape(p.dp)

fun MainActivity.url(u: String) {
    runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(u))) }
        .onFailure { vm.msg("Нет браузера", "No browser") }
}

@Composable
fun CircleIcon(icon: ImageVector, label: String, action: () -> Unit) {
    IconButton(
        onClick = action,
        modifier = Modifier.background(fg.copy(.065f), CircleShape).size(46.dp),
    ) {
        Icon(icon, label, tint = fg, modifier = Modifier.size(24.dp))
    }
}

@Composable
fun Action(label: String, enabled: Boolean = true, go: () -> Unit) {
    val a = LocalHost.current
    val sounds = LocalSounds.current
    val view = LocalView.current
    Button(
        onClick = {
            if (a.vault.yes("haptic", true))
                view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
            sounds.play(0)
            go()
        },
        modifier = Modifier.fillMaxWidth().heightIn(min = 58.dp),
        shape = CircleShape,
        enabled = enabled,
        colors =
            ButtonDefaults.buttonColors(
                containerColor = fg,
                contentColor = MaterialTheme.colorScheme.background,
            ),
    ) {
        Text(label, fontFamily = Heavy, fontWeight = FontWeight.Black, fontSize = 19.sp)
    }
}

@Composable
fun Section(title: String) {
    Text(
        title,
        color = soft,
        fontSize = 14.sp,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(top = 10.dp, start = 5.dp, bottom = 1.dp),
    )
}

@Composable
fun Info(message: String) {
    Text(
        message,
        fontSize = 14.sp,
        color = soft,
        lineHeight = 20.sp,
        modifier = Modifier.padding(horizontal = 5.dp, vertical = 3.dp),
    )
}

@Composable
fun Cell(
    title: String,
    sub: String = "",
    icon: ImageVector? = null,
    checked: Boolean? = null,
    end: String = "",
    enabled: Boolean = true,
    go: (() -> Unit)? = null,
) {
    Row(
        Modifier.fillMaxWidth()
            .clip(rounded(21))
            .background(panel)
            .then(if (go != null) Modifier.clickable(enabled = enabled) { go() } else Modifier)
            .padding(15.dp, 13.dp)
            .alpha(if (enabled) 1f else .53f),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (icon != null) Icon(icon, null, tint = accent, modifier = Modifier.size(23.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = fg, fontWeight = FontWeight.Bold, fontSize = 16.sp)
            if (sub.isNotEmpty()) Text(sub, fontSize = 13.sp, lineHeight = 17.sp, color = soft)
        }
        if (end.isNotEmpty()) Text(end, fontSize = 14.sp, color = soft)
        if (checked != null) Switch(checked, onCheckedChange = null, enabled = enabled)
        else if (go != null) Icon(Icons.Rounded.ChevronRight, null, tint = soft)
    }
}

@Composable
fun Toggle(
    label: String,
    key: String,
    initial: Boolean = false,
    sub: String = "",
    enabled: Boolean = true,
    after: (Boolean) -> Unit = {},
) {
    LocalRevision.current
    val v = LocalModel.current.v
    val on = v.yes(key, initial)
    Cell(label, sub, checked = on, enabled = enabled) {
        v.put(key, !on)
        after(!on)
    }
}

@Composable
fun Choices(labels: List<String>, key: String, initial: Int = 0, enabled: Boolean = true) {
    LocalRevision.current
    val v = LocalModel.current.v
    Column(
        Modifier.fillMaxWidth().clip(rounded(18)).background(panel).alpha(if (enabled) 1f else .55f)
    ) {
        labels.forEachIndexed { i, label ->
            Row(
                Modifier.fillMaxWidth().clickable(enabled) { v.put(key, i) }.padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(v.num(key, initial) == i, onClick = null)
                Spacer(Modifier.width(10.dp))
                Text(label, color = fg)
            }
        }
    }
}

@Composable
fun Logo() {
    val color = fg
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("W", fontFamily = Heavy, fontSize = 26.sp, fontWeight = FontWeight.Black)
        Canvas(Modifier.size(38.dp, 21.dp)) {
            for (x in listOf(.248f, .752f)) {
                val c = Offset(x * size.width, center.y)
                drawCircle(color, size.width * .24f, c)
                drawCircle(Paper, size.width * .151f, c)
                drawCircle(Ink, size.width * .087f, c + Offset(1.7.dp.toPx(), 0f))
            }
        }
        Text("MI", fontFamily = Heavy, fontSize = 26.sp, fontWeight = FontWeight.Black)
    }
}

@Composable
fun Screens(a: MainActivity, m: Model) {
    val v = m.v
    val change by v.version.collectAsStateWithLifecycle()
    val s by state.collectAsStateWithLifecycle()
    val theme = v.num("theme",2)
    val dark = theme == 2 || theme == 3 || (theme == 0 && isSystemInDarkTheme())
    val bg = if (theme == 3) Color.Black else if (dark) Color(0xFF0D0B16) else Color(0xFFFFF1E9)
    val color = if (dark) Color(0xFFF8F5FF) else Ink
    val colors =
        if (dark)
            darkColorScheme(
                background = bg,
                surface = Color(0xFF181425),
                onBackground = color,
                onSurface = color,
                primary = Color(0xFFFF995D),
                onPrimary = Ink, secondary=Color(0xFF9874F5),error=Color(0xFFF06575),surfaceVariant=Color(0xFF272238),
            )
        else
            lightColorScheme(
                background = bg,
                surface = Color(0xFFFFFBF7),
                onBackground = color,
                onSurface = color,
                primary = Color(0xFFAE390E),
                onPrimary = Color.White,
            )
    val sounds = remember { Feedback(a) }
    DisposableEffect(Unit) { onDispose { sounds.close() } }
    var last by remember { mutableStateOf(s.phase) }
    LaunchedEffect(s.phase) {
        if (last != s.phase)
            when (s.phase) {
                Phase.ONLINE -> sounds.play(2)
                Phase.STARTING -> sounds.play(1)
                Phase.OFF -> sounds.play(3)
                else -> Unit
            }
        last = s.phase
    }
    // Read private state in composition. Reading it inside SideEffect doesn't subscribe
    // this window to a text edit or to completion of the asynchronous profile load.
    val secure = m.page==Page.ADD ||
        ((m.page==Page.PROFILE || m.welcoming && m.page==Page.HOME) && m.privateProfile) ||
        v.yes("lock") || v.yes("blockShots")
    SideEffect {
        WindowCompat.getInsetsController(a.window, a.window.decorView).apply {
            isAppearanceLightStatusBars = !dark
            isAppearanceLightNavigationBars = !dark
        }
        if(secure) a.window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        else a.window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
    }
    CompositionLocalProvider(
        LocalModel provides m,
        LocalHost provides a,
        LocalSounds provides sounds,
        LocalContentColor provides color,
        LocalRevision provides change,
    ) {
        MaterialTheme(colorScheme = colors) {
            Box(
                Modifier.fillMaxSize()
                    .background(bg)
                    .safeDrawingPadding()
                    .imePadding()
            ) {
                if (!m.unlocked)
                    Column(Modifier.align(Alignment.Center).padding(28.dp)) {
                        Action(t("Разблокировать", "Unlock")) { a.unlock() }
                    }
                else {
                    BackHandler(m.page != Page.HOME) { m.back() }
                    when (m.page) {
                        Page.HOME -> if(m.welcoming && !s.phase.busy()) Welcome() else Home(s, change)
                        else -> Details(m.page, s, change)
                    }
                    if (m.confirm != "") Confirm(s)
                }
            }
        }
    }
}

val LocalRevision = compositionLocalOf { 0 }

@Composable
fun Confirm(s: Live) {
    val a = LocalHost.current
    val m = a.vm
    val v = m.v
    val what = m.confirm
    val text =
        when (what) {
            "consent" -> if (v.selected()?.imported==true)
                t("Выбранные приложения будут использовать сервер твоего провайдера. Проверка соединения и DNS используют Google и Cloudflare. Проверяем адрес выхода через ipify. Публичные узлы не используются.",
                  "Selected apps use your subscription provider. Checks and DNS use Google and Cloudflare. Exit checks use ipify. Public relays are excluded.")
                else if (v.selected()?.shared == true)
                t("WOOMI получит адреса из открытых списков GitHub и Shadowmere. Через выбранный узел пойдёт трафик приложений. Владелец узла может записывать твой IP и видеть незашифрованные данные. Используй только для тестов. DNS и проверка связи через Cloudflare и Google. Проверяем адрес выхода через ipify.",
                  "WOOMI gets public relays from GitHub and Shadowmere. Operators may log your IP and see unencrypted app traffic. Use for testing only. DNS and connectivity checks use Cloudflare and Google. Exit checks use ipify.")
                else t(
                    "WOOMI направит выбранный трафик через твой сервер WireGuard. В режиме «Все» это весь интернет-трафик, кроме явных исключений. Для проверки через VPN отправляем HTTPS-запросы Google или Cloudflare. Адрес выхода проверяем через ipify. VPNBook сохраняет исходный IP и время подключения до недели. Не используй тестовые узлы для конфиденциальных данных.",
                    "WOOMI routes selected traffic through your WireGuard provider. All mode routes internet traffic except explicit exclusions. Checks use Google or Cloudflare HTTPS over the VPN. Exit checks use ipify. VPNBook retains your IP and connection time for up to a week. Avoid sensitive data on test nodes.",
                )
            "wipe" ->
                t(
                    "Все данные приложения и ключи будут удалены.",
                    "All local data and keys will be deleted.",
                )
            "remove" -> t("Удалить профиль и его ключ?", "Delete profile and its key?")
            else ->
                t(
                    "Без системной блокировки трафик может пойти напрямую. При включённой блокировке интернет может стать недоступен.",
                    "Traffic may go outside the VPN. With Android lockdown enabled, internet access may stop.",
                )
        }
    AlertDialog(
        onDismissRequest = { m.confirm = "" },
        containerColor = panel,
        title = {
            Text(
                when (what) {
                    "consent" -> t("Как работает VPN", "How it works")
                    "off" -> t("Отключить VPN?", "Disconnect?")
                    else -> t("Подтверждение", "Confirm")
                },
                color = fg,
            )
        },
        text = { Text(text, color = fg) },
        dismissButton = { TextButton({ m.confirm = "" }) { Text(t("Отмена", "Cancel")) } },
        confirmButton = {
            TextButton({
                m.confirm = ""
                when (what) {
                    "off" -> if (s.phase.busy()) a.command("stop")
                    "consent" -> {
                        v.put(v.consent(), true)
                        a.connect()
                    }
                    "remove" -> if (!s.phase.busy()) v.delete(m.selectedForDelete)
                    "wipe" ->
                        if (!s.phase.busy()) {
                            v.wipe()
                            samples.value = emptyList()
                            state.value = Live()
                            a.surfaces(state.value)
                            a.finishAndRemoveTask()
                        }
                }
            }) {
                Text(
                    when (what) {
                        "consent" -> t("Согласен", "I agree")
                        "off" -> t("Отключить", "Disconnect")
                        else -> t("Удалить", "Delete")
                    }
                )
            }
        },
    )
}

@Composable
fun Home(s: Live, rev: Int) {
    val a = LocalHost.current
    val m = a.vm
    val v = m.v
    val p = v.selected()
    val quick=BuildConfig.PERSONAL && p==null && v.list().isEmpty() && v.set("subs").isEmpty()
    val active = s.phase.busy()
    val on = s.phase==Phase.ONLINE
    val waiting = s.phase in listOf(Phase.STARTING,Phase.CHECKING,Phase.LOST,Phase.WAITING)
    val star = if(fg==Ink) Color(0xFF7646C2) else Color(0xFFC8B5FF)
    val tint = when { on->if(fg==Ink) Color(0xFF037966) else Color(0xFF65DFC0); s.phase==Phase.FAILED->MaterialTheme.colorScheme.error;else->accent }
    val shape=rounded(25)
    val cap=LocalView.current
    val sounds=LocalSounds.current
    var tick by remember { mutableLongStateOf(0L) }
    LaunchedEffect(s.resumeAt) {
        while (s.resumeAt>0) {tick=System.currentTimeMillis();delay(1000)}
    }
    var totals by remember(s.phase) { mutableStateOf(false) }
    val sub = when(s.phase) {
        Phase.ONLINE -> elapsed((SystemClock.elapsedRealtime()-s.since).coerceAtLeast(0)/1000)+
            if(totals) "    ↓ "+bytes(s.rx)+"    ↑ "+bytes(s.tx) else "    ↓ "+bytes(s.down)+"/s    ↑ "+bytes(s.up)+"/s"
        Phase.STARTING -> when {
            p?.shared!=true -> t("Открываю туннель","Starting tunnel")
            s.reason.isEmpty() -> t("Обновляю список серверов","Updating server list")
            else -> t("Проверяю узлы","Testing relays")+"  ·  "+s.reason
        }
        Phase.STOPPING -> t("Закрываю туннель","Closing tunnel")
        Phase.OFF -> if(quick || p?.shared==true)t("Вуми найдёт доступный публичный узел","Woomi will look for an available public relay") else if(p==null)t("Добавь свой профиль или выбери сервер","Import your profile or choose a server")
            else t("Нажми кнопку или проведи вправо","Tap the button or slide right")
        Phase.PAUSED -> elapsed(((s.resumeAt-tick)/1000).coerceIn(0,3600))
        Phase.FAILED -> when(s.reason){
            "permission","revoked"->t("Проверь разрешение VPN в Android","Check Android VPN permission")
            "resolve"->t("Не найден адрес узла. Обнови подписку или смени сеть","Host unavailable. Refresh subscription or switch networks")
            "provider"->t("Узел подписки не прошёл проверку. Выбери другой в списке","Subscription server failed verification. Choose another")
            "pool"->t("Серверы не ответили. Повтори поиск или смени сеть","No relay answered. Retry or switch networks")
            "directory"->t("Списки серверов недоступны. Проверь интернет","No directory available. Check your internet")
            "path"->t("Интернет через VPN недоступен. Повтори подбор","No internet through VPN. Try another relay")
            "expired"->t("Доступ истёк. Обнови профиль WOOMI","Access expired. Refresh your WOOMI profile")
            "timeout"->t("Не подтверждены DNS, адрес выхода или ответ сервера. Проверь профиль.","DNS, exit address or HTTPS check failed. Check the profile.")
            "network"->t("Проверь настройки сети","Check your network settings")
            else->t("Проверь профиль и сеть","Check your profile and network")
        }
        Phase.WAITING -> t("Жду подходящую сеть","Waiting for a network")
        Phase.LIMITED -> t("Только маршруты профиля","Profile routes only")
        Phase.LOST -> t("Проверяю связь повторно","Checking again")
        else -> t("Проверяю интернет через VPN","Checking internet via VPN")
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val compact = maxHeight<690.dp || LocalDensity.current.fontScale>1.17f
        Column(Modifier.fillMaxSize(),horizontalAlignment=Alignment.CenterHorizontally){
            Row(Modifier.fillMaxWidth().padding(20.dp,if(compact)4.dp else 10.dp),verticalAlignment=Alignment.CenterVertically){
                Logo()
                Spacer(Modifier.width(6.dp))
                Text("ALIVE",color=accent,letterSpacing=1.1.sp,fontSize=10.sp,fontWeight=FontWeight.ExtraBold,
                    modifier=Modifier.background(accent.copy(.105f),rounded(9)).border(.8.dp,accent.copy(.23f),rounded(9)).padding(8.dp,4.dp))
                Spacer(Modifier.weight(1f))
                CircleIcon(Icons.Rounded.PersonOutline,t("Профиль","Profile")){m.show(Page.PROFILE)}
                Spacer(Modifier.width(10.dp))
                CircleIcon(Icons.Rounded.Tune,t("Настройки","Settings")){m.show(Page.SETTINGS)}
            }
            Spacer(Modifier.height(if(compact)0.dp else 10.dp))
            Row(Modifier.clip(CircleShape).clickable(enabled=on){totals=!totals}.padding(horizontal=14.dp,vertical=4.dp),
                verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
                if(waiting) CircularProgressIndicator(Modifier.size(20.dp),color=tint,strokeWidth=2.5.dp)
                else Box(Modifier.size(33.dp).background(tint.copy(.13f),CircleShape)
                    .border(1.dp,tint.copy(.22f),CircleShape),contentAlignment=Alignment.Center){
                    Icon(when{on->Icons.Rounded.VerifiedUser;s.phase==Phase.FAILED->Icons.Rounded.ErrorOutline;else->Icons.Rounded.LockOpen},
                        null,tint=tint,modifier=Modifier.size(19.dp))
                }
                Text(s.phase.label(v.ru),fontFamily=Heavy,color=if(on)tint else fg,fontWeight=FontWeight.Black,
                    fontSize=if(compact||waiting)22.sp else 28.sp,letterSpacing=(-.72).sp,lineHeight=33.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
                if(on) Icon(if(totals)Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,t("Подробности","Details"),tint=tint)
            }
            // Keep the 3D surface dimensions unchanged through STARTING, ONLINE, LOST and OFF.
            Column(Modifier.fillMaxWidth().height(if(LocalDensity.current.fontScale>1.17f)62.dp else if(on)46.dp else 40.dp),
                horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.Center){
                Text(sub,color=soft,fontSize=13.sp,lineHeight=17.sp,textAlign=TextAlign.Center,maxLines=if(on)1 else 2,
                    modifier=Modifier.clip(CircleShape).clickable(enabled=on,onClickLabel=t("Скорость или трафик","Speed or totals")){totals=!totals}.padding(12.dp,3.dp))
                if(on)Throughput(star)
            }
            Box(Modifier.fillMaxWidth().weight(1f)){
                Pet(s,Modifier.fillMaxSize())
            }
            AnimatedVisibility(on && totals) {
                Column(Modifier.fillMaxWidth().padding(horizontal=18.dp,vertical=6.dp)
                    .clip(rounded(22)).background(tint.copy(.09f)).clickable{m.show(Page.DATA)}.padding(14.dp)){
                    Text(t("Маршрут и DNS проверены","Route and DNS checked")+"  ·  HTTPS "+(s.time ?: "—")+" ms",color=tint,fontWeight=FontWeight.Bold,fontSize=14.sp)
                    Text(s.protocol+"   ↓ "+bytes(s.down)+"/s   ↑ "+bytes(s.up)+"/s",color=fg,fontSize=13.sp)
                    Info(if(v.num("mode")==0)t("Полный туннель","Full tunnel") else t("Проверен маршрут WOOMI в правилах приложений","Checked WOOMI's route in the VPN app list"))
                }
            }
            Column(Modifier.fillMaxWidth().padding(horizontal=13.dp).padding(bottom=4.dp)
                .clip(rounded(34)).background(Brush.verticalGradient(listOf(star.copy(.108f),panel.copy(.93f),panel.copy(.32f))))
                .border(1.dp,Brush.verticalGradient(listOf(star.copy(.28f),star.copy(.045f))),rounded(34))
                .padding(horizontal=10.dp),horizontalAlignment=Alignment.CenterHorizontally){
                Row(Modifier.fillMaxWidth().clip(shape)
                    .clickable{m.show(Page.NODES)}.padding(10.dp,if(compact)10.dp else 15.dp),
                    verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)){
                    Box(Modifier.size(48.dp).background(Brush.linearGradient(listOf(star.copy(.27f),star.copy(.06f))),rounded(17))
                        .border(1.dp,star.copy(.18f),rounded(17)),contentAlignment=Alignment.Center){
                        Icon(if(quick || p?.shared==true)Icons.Rounded.Bolt else if(p?.imported==true)Icons.Rounded.Key else Icons.Rounded.Public,null,tint=star,modifier=Modifier.size(26.dp))
                    }
                    Column(Modifier.weight(1f)){
                        Text(if(s.relay.isNotBlank() && p?.imported!=true)v.poolName(s.reason.toIntOrNull()?:0) else p?.title(v)?:if(quick)t("Автовыбор","Automatic")else t("Выбрать сервер","Select server"),
                            fontFamily=Heavy,color=fg,fontWeight=FontWeight.Black,fontSize=18.sp,lineHeight=22.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
                        Text(when{
                            p?.imported==true->v.str("subProtocol")+"  ·  "+t("Моя подписка","My subscription")
                            s.relay.isNotBlank()->s.relay+"  ·  "+s.protocol
                            quick -> t("Сторонние узлы  ·  Только для теста","Third-party relays  ·  Testing only")
                            p==null->t("Импорт ключа или файла WireGuard","Import a key or WireGuard file")
                            p.shared->t("Публичная сеть  ·  Только тест","Public network  ·  Test only")
                            else->"WireGuard"
                        },fontSize=12.sp,lineHeight=17.sp,color=soft,maxLines=1,overflow=TextOverflow.Ellipsis)
                    }
                    if(on && s.time!=null)Text("${s.time} ms",fontSize=12.sp,color=tint,modifier=Modifier.clip(CircleShape).background(tint.copy(.13f)).padding(8.dp,4.dp))
                    Box(Modifier.size(34.dp).background(fg.copy(.06f),CircleShape),contentAlignment=Alignment.Center){
                        Icon(Icons.Rounded.UnfoldMore,null,tint=fg,modifier=Modifier.size(19.dp))
                    }
                }
                Spacer(Modifier.height(2.dp))
                PulseSwitch(when {
                    s.phase==Phase.PAUSED ->t("Продолжить","Resume")
                    s.phase==Phase.STOPPING ->t("Отключение","Stopping")
                    waiting -> t("Подключение","Connecting")
                    active ->t("Отключить","Disconnect")
                    s.phase==Phase.FAILED -> t("Повторить","Try again")
                    else -> t("Подключить","Connect")
                },on,waiting,compact,s.phase!=Phase.STOPPING){
                    if(v.yes("haptic",true))cap.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
                    sounds.play(0)
                    a.toggle()
                }
                Row(Modifier.fillMaxWidth().padding(vertical=if(compact)1.dp else 7.dp),
                    horizontalArrangement=Arrangement.SpaceEvenly,verticalAlignment=Alignment.CenterVertically){
                    TextButton(onClick={m.show(Page.APPS)},contentPadding=PaddingValues(3.dp)){
                        Icon(Icons.Rounded.Apps,null,Modifier.size(19.dp),tint=star)
                        Text(t("  Приложения","  Apps"),color=fg,fontSize=13.sp)
                    }
                    Box(Modifier.size(1.dp,18.dp).background(fg.copy(.15f)))
                    TextButton(onClick={m.show(Page.DATA)},contentPadding=PaddingValues(3.dp)){
                        Icon(Icons.Rounded.Insights,null,Modifier.size(20.dp),tint=star)
                        Text(t("  Статистика","  Statistics"),color=fg,fontSize=13.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun Throughput(color:Color) {
    val history by samples.collectAsStateWithLifecycle()
    Canvas(Modifier.fillMaxWidth(.56f).height(18.dp)){
        val series=history.takeLast(28)
        val peak=(series.maxOfOrNull { it.first+it.second } ?: 0L).coerceAtLeast(1)
        val step=size.width/28
        for(i in 0 until 28){
            val value=series.getOrNull(i+series.size-28)
            val h=if(value==null) 0f else (value.first+value.second).toFloat()/peak
            val x=(i+.5f)*step
            val span=(size.height*.34f)*kotlin.math.sqrt(h)
            drawLine(color.copy(if(value==null).18f else .88f),Offset(x,center.y-span),
                Offset(x,center.y+span),step*.46f,StrokeCap.Round)
        }
    }
}

// One tap even when the thumb is moving. The thumb crosses the stitch line
// only after the tunnel has actually passed the internet check.
@Composable
internal fun PulseSwitch(label:String,on:Boolean,waiting:Boolean,compact:Boolean,enabled:Boolean,click:()->Unit){
    val interaction=remember{MutableInteractionSource()}
    val pressed by interaction.collectIsPressedAsState()
    val scale=animateFloatAsState(if(pressed).961f else 1f,tween(120),label="press")
    val origin=if(on)1f else 0f
    var drag by remember(on,waiting,enabled){mutableStateOf<Float?>(null)}
    val target=if(waiting).12f else origin
    val slide by animateFloatAsState(drag ?: target,spring(dampingRatio=.84f,stiffness=470f),label="slide")
    val travel=drag ?: slide
    val currentClick by rememberUpdatedState(click)
    val description = if(waiting)t("Отменить подключение","Cancel connection") else label
    val start by animateColorAsState(if(on)Color(0xFFA2F3DE) else Color(0xFFFFB77D),label="top")
    val end by animateColorAsState(if(on)Color(0xFF47C9AF) else Color(0xFFFF632F),label="base")
    val loop=rememberInfiniteTransition(label="current")
    val drift=loop.animateFloat(0f,1f,infiniteRepeatable(tween(if(waiting)1450 else 3250,easing=LinearEasing)),label="beam")
    val height=if(compact)60.dp else 72.dp
    val thumb=height-14.dp
    Box(Modifier.fillMaxWidth().height(height)
        .graphicsLayer { scaleX=scale.value;scaleY=scale.value }
        .shadow(10.dp,CircleShape,ambientColor=end,spotColor=end).clip(CircleShape)
        .background(Brush.horizontalGradient(if(on)listOf(end,lerp(end,start,.44f),start) else listOf(start,Color(0xFFFF9557),end)))
        .border(1.dp,Color.White.copy(.46f),CircleShape)
        .semantics { stateDescription=description }
        .pointerInput(on,waiting,enabled) {
            if(enabled && !waiting) {
                val range=(size.width-height.toPx()).coerceAtLeast(1f)
                try {
                    detectHorizontalDragGestures(
                        onDragStart={drag=origin}, onDragCancel={drag=null},
                        onDragEnd={
                            val accepted=commitSwipe(on,drag ?: origin)
                            drag=null
                            if(accepted)currentClick()
                        }
                    ){event,dx->
                        event.consume()
                        drag=((drag ?: origin)+dx/range).coerceIn(0f,1f)
                    }
                } finally {drag=null}
            }
        }
        .clickable(interactionSource=interaction,indication=null,enabled=enabled,role=Role.Button,onClickLabel=description,onClick=click),
        contentAlignment=Alignment.Center){
        Canvas(Modifier.fillMaxSize()){
            val h=size.height
            val w=size.width
            val phase=drift.value
            drawRect(Brush.verticalGradient(listOf(Color.White.copy(.29f),Color.Transparent,Ink.copy(.08f))))
            drawRoundRect(Color.White.copy(.40f),Offset(3.dp.toPx(),3.dp.toPx()),Size(w-6.dp.toPx(),h-6.dp.toPx()),
                cornerRadius=CornerRadius(h/2),style=Stroke(.8.dp.toPx()))
            val glowX=h*.5f+(w-h)*travel
            drawCircle(Brush.radialGradient(listOf(Color.White.copy(.51f),Color.Transparent),Offset(glowX,center.y),1.14f*h),1.14f*h,Offset(glowX,center.y))
            val beam=if(on)(1-phase)*(w+3*h)-1.5f*h else phase*(w+3*h)-1.5f*h
            drawRect(Brush.linearGradient(listOf(Color.Transparent,Color.White.copy(.25f),Color.Transparent),
                Offset(beam-h*.67f,0f),Offset(beam+h*.67f,h*.47f)))
            val sign=if(on)-1f else 1f
            for(i in 0..2){
                val x=if(on)(22+8*i).dp.toPx() else w-(22+8*i).dp.toPx()
                val r=5.dp.toPx()
                val brightness=.22f+.40f*(.5f+.5f*cos(phase*12.56637f+i*.81f))
                val c=Ink.copy(brightness*(if(on)travel else 1-travel))
                for(y in listOf(-1f,1f))
                    drawLine(c,Offset(x-sign*r,center.y+r*y),Offset(x,center.y),2.35.dp.toPx(),StrokeCap.Round)
            }
        }
        BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal=7.dp)){
            val width=maxWidth-thumb
            Box(Modifier.offset{IntOffset((width.toPx()*travel).toInt(),0)}.size(thumb)
                .shadow(6.dp,CircleShape).background(Brush.verticalGradient(listOf(Color(0xFF33283D),Color(0xFF161321))),CircleShape)
                .border(1.3.dp,Color.White.copy(.63f),CircleShape),contentAlignment=Alignment.Center){
                if(waiting)CircularProgressIndicator(Modifier.size(33.dp),color=start,strokeWidth=1.5.dp)
                Icon(when{waiting->Icons.Rounded.Stop;on->Icons.Rounded.Lock;else->Icons.Rounded.PowerSettingsNew},
                    null,Modifier.size(if(waiting)19.dp else 29.dp),tint=start)
            }
        }
        Text(label,Modifier.alpha(if(drag!=null).24f else 1f).padding(start=if(waiting)thumb+33.dp else thumb+8.dp,end=if(waiting)32.dp else thumb+8.dp),color=Ink,fontFamily=Heavy,
            fontWeight=FontWeight.Black,fontSize=if(compact)18.sp else 21.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
    }
}
