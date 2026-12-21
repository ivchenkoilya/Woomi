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
    @Composable get() = Iris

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
        modifier = Modifier.size(44.dp).background(lerp(panel,Iris,.055f), CircleShape),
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
        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).background(Sunrise,CircleShape),
        shape = CircleShape,
        enabled = enabled,
        colors =
            ButtonDefaults.buttonColors(
                containerColor = Color.Transparent,
                contentColor = Ink,
            ),
    ) {
        Text(label, fontFamily = Heavy, fontWeight = FontWeight.Black, fontSize = 19.sp)
    }
}

@Composable
fun Section(title: String) {
    Text(
        title,
        color = fg,
        fontFamily = Heavy,
        fontSize = 18.sp,
        fontWeight = FontWeight.Black,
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
            .glass(19)
            .then(if (go != null) Modifier.clickable(enabled = enabled) { go() } else Modifier)
            .padding(15.dp, 13.dp)
            .alpha(if (enabled) 1f else .53f),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (icon != null) Icon(icon, null, tint = accent, modifier = Modifier.size(23.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = fg, fontFamily=Heavy, fontWeight = FontWeight.Black, fontSize = 16.sp)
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
        Modifier.fillMaxWidth().glass(19).alpha(if (enabled) 1f else .55f)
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
    val bg = if (theme == 3) Color.Black else if (dark) Color(0xFF0D0A1B) else Color(0xFFFFF1E9)
    val color = if (dark) Color(0xFFF8F5FF) else Ink
    val colors =
        if (dark)
            darkColorScheme(
                background = bg,
                surface = Color(0xFF1A162B),
                onBackground = color,
                onSurface = color,
                primary = Color(0xFFFF9F68),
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
                t("WOOMI получит адреса из открытых списков GitHub и Shadowmere. Через выбранный узел пойдёт трафик приложений. Владелец узла может записывать твой IP и видеть незашифрованные данные. DNS и проверка связи через Cloudflare и Google. Проверяем адрес выхода через ipify.",
                  "WOOMI gets public relays from GitHub and Shadowmere. Operators may log your IP and see unencrypted app traffic. DNS and connectivity checks use Cloudflare and Google. Exit checks use ipify.")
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

// Several thin falloff bands keep the glow on the GPU without allocating a blurred bitmap.
private fun Modifier.halo(color:Color,radius:Dp,strength:Float)=drawWithCache {
    val spread=radius.toPx()
    val layers=List(13){ i->
        val d=(i+1)/13f
        val pad=d*spread
        val bounds=Size(size.width+pad*2,size.height+pad*2)
        val corner=CornerRadius(size.height*.47f+pad)
        Triple(Offset(-pad,-pad+spread*.17f),bounds,corner)
    }
    onDrawBehind{
        layers.forEachIndexed {i,(offset,bounds,corner)->
            drawRoundRect(color.copy(strength*(1f-i/13f)/7f),offset,bounds,corner)
        }
    }
}

@Composable
private fun Modifier.relayGlass(on:Boolean):Modifier{
    val glow=if(on)Mint else Color(0xFFAA80FF)
    val base=panel
    val light=fg==Ink
    val shape=rounded(24)
    return halo(glow,11.dp,if(light).1f else .16f)
        .clip(shape).background(base).drawWithCache{
            val wash=Brush.radialGradient(listOf(glow.copy(if(light).18f else .30f),glow.copy(0f)),
                Offset(22.dp.toPx(),0f),size.width*.57f)
            onDrawBehind{drawRect(wash)}
        }.border(1.dp,Brush.linearGradient(listOf(glow.copy(.82f),Iris.copy(.21f),glow.copy(.48f))),shape)
}

@Composable
private fun AutoBolt(on:Boolean){
    val col=if(on)Mint else Color(0xFFC49CFF)
    Box(Modifier.size(41.dp).halo(col,8.dp,.34f)
        .background(Brush.linearGradient(listOf(lerp(col,Color.White,.31f),
            if(on)Color(0xFF179888) else Color(0xFF9157F7),Color(0xFF453074))),CircleShape)
        .border(1.dp,Color.White.copy(.51f),CircleShape),contentAlignment=Alignment.Center){
        Icon(Icons.Rounded.Bolt,null,Modifier.size(29.dp),tint=Color.White)
    }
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
    val tint = when { on->if(fg==Ink) Color(0xFF037966) else Color(0xFF65DFC0); s.phase==Phase.FAILED->MaterialTheme.colorScheme.error;else->accent }
    val cap=LocalView.current
    val sounds=LocalSounds.current
    var tick by remember { mutableLongStateOf(0L) }
    LaunchedEffect(s.resumeAt) {
        while (s.resumeAt>0) {tick=System.currentTimeMillis();delay(1000)}
    }
    var totals by remember(s.phase) { mutableStateOf(false) }
    val sub = when(s.phase) {
        Phase.ONLINE -> elapsed((SystemClock.elapsedRealtime()-s.since).coerceAtLeast(0)/1000)
        Phase.STARTING -> when {
            p?.shared!=true -> t("Открываю туннель","Starting tunnel")
            s.reason.isEmpty() -> t("Обновляю список серверов","Updating server list")
            else -> t("Проверяю узлы","Testing relays")+"  ·  "+s.reason
        }
        Phase.STOPPING -> t("Закрываю туннель","Closing tunnel")
        Phase.OFF -> if(quick || p?.shared==true)t("Выбери сервер или доверься Вуми","Choose a server or let Woomi decide") else if(p==null)t("Добавь свой профиль или выбери сервер","Import your profile or choose a server")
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
    BoxWithConstraints(Modifier.fillMaxSize(),contentAlignment=Alignment.TopCenter) {
        val compact=maxHeight<670.dp || maxWidth<350.dp
        val inset=if(compact)12.dp else 16.dp
        val tall=LocalDensity.current.fontScale>1.3f
        val minimum=if(tall)640.dp else 535.dp
        val height=maxHeight.coerceAtLeast(minimum)
        val scroll=if(maxHeight<minimum)Modifier.verticalScroll(rememberScrollState()) else Modifier
        Column(Modifier.widthIn(max=620.dp).fillMaxWidth().then(scroll).height(height),
            horizontalAlignment=Alignment.CenterHorizontally){
            Row(Modifier.fillMaxWidth().padding(horizontal=inset+3.dp,vertical=if(compact)3.dp else 8.dp),
                verticalAlignment=Alignment.CenterVertically){
                CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density,if(this@BoxWithConstraints.maxWidth<342.dp).83f else 1f)){
                    Logo()
                    if(this@BoxWithConstraints.maxWidth>314.dp){
                        Spacer(Modifier.width(7.dp))
                        Text("ALIVE",color=accent,letterSpacing=.7.sp,fontFamily=Heavy,fontSize=10.sp,
                            modifier=Modifier.background(accent.copy(.09f),rounded(9))
                                .border(.8.dp,accent.copy(.31f),rounded(9)).padding(8.dp,4.dp))
                    }
                }
                Spacer(Modifier.weight(1f))
                CircleIcon(Icons.Rounded.PersonOutline,t("Профиль","Profile")){m.show(Page.PROFILE)}
                Spacer(Modifier.width(10.dp))
                CircleIcon(Icons.Rounded.Tune,t("Настройки","Settings")){m.show(Page.SETTINGS)}
            }
            Column(Modifier.fillMaxWidth().clip(rounded(22))
                .clickable(enabled=on,onClickLabel=t("Сведения о подключении","Connection details")){totals=true}
                .padding(horizontal=14.dp,vertical=if(compact)1.dp else 6.dp),
                horizontalAlignment=Alignment.CenterHorizontally){
                Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
                    if(waiting)CircularProgressIndicator(Modifier.size(24.dp),color=tint,strokeWidth=2.5.dp)
                    else if(s.phase==Phase.FAILED)Icon(Icons.Rounded.ErrorOutline,null,Modifier.size(28.dp),tint=tint)
                    else StatusLock(on,tint)
                    Fit(if(on)t("VPN включён","VPN on") else s.phase.label(v.ru),if(compact)23 else 26,
                        Modifier.weight(1f,fill=false),min=15)
                }
                Spacer(Modifier.height(4.dp))
                if(on) Row(verticalAlignment=Alignment.CenterVertically){
                    Box(Modifier.size(9.dp).background(Good,CircleShape))
                    Spacer(Modifier.width(9.dp))
                    Fit(sub,17,heavy=false)
                } else Text(sub,color=if(s.phase==Phase.FAILED)tint else Iris,fontSize=if(compact)13.sp else 14.sp,
                    fontWeight=FontWeight.Medium,lineHeight=18.sp,textAlign=TextAlign.Center)
            }
            Pet(s,Modifier.fillMaxWidth().weight(1f))
            Column(Modifier.fillMaxWidth().padding(horizontal=inset),verticalArrangement=Arrangement.spacedBy(if(compact)11.dp else 16.dp)){
                val auto=quick || p?.shared==true
                val name=if(s.relay.isNotBlank() && p?.imported!=true)v.poolName(s.reason.toIntOrNull()?:0)
                    else p?.title(v)?:if(quick)t("Автовыбор","Automatic") else t("Выбрать сервер","Select server")
                Row(Modifier.fillMaxWidth().relayGlass(on).clickable{m.show(Page.NODES)}
                    .padding(if(compact)11.dp else 14.dp,if(compact)9.dp else 12.dp),
                    verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
                    if(auto)AutoBolt(on) else ServerMark(name)
                    Column(Modifier.weight(1f)){
                        Fit(placeTitle(name),17)
                        Fit(when{
                            p?.imported==true->v.str("subProtocol")+"  ·  "+t("Мой сервер","My server")
                            s.relay.isNotBlank()->s.relay+"  ·  "+s.protocol
                            auto->t("По скорости соединения","By connection speed")
                            p==null->t("Ссылка, QR-код или файл","Link, QR code or file")
                            else->"WireGuard"
                        },13,color=Iris,heavy=false,min=10)
                    }
                    if(on && s.time!=null)ResponseTime(s.time)
                    Box(Modifier.size(29.dp).background(Iris.copy(.095f),CircleShape),contentAlignment=Alignment.Center){
                        Icon(Icons.Rounded.ChevronRight,null,Modifier.size(21.dp),tint=fg)
                    }
                }
                PulseSwitch(when {
                    s.phase==Phase.PAUSED ->t("Продолжить","Resume")
                    s.phase==Phase.STOPPING ->t("Отключение","Stopping")
                    waiting -> t("Отменить","Cancel")
                    active ->t("Отключить","Disconnect")
                    s.phase==Phase.FAILED -> t("Повторить","Try again")
                    else -> t("Подключить","Connect")
                },on || s.phase==Phase.LIMITED,waiting,compact,s.phase!=Phase.STOPPING){
                    if(v.yes("haptic",true))cap.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
                    sounds.play(0)
                    a.toggle()
                }
            }
            Spacer(Modifier.height(if(compact)2.dp else 8.dp))
            OrbitNav(Page.HOME)
        }
    }
    if(on && totals)AlertDialog(onDismissRequest={totals=false},containerColor=panel,
        title={Text(t("Подключение","Connection"),fontFamily=Heavy)},
        text={Column(verticalArrangement=Arrangement.spacedBy(10.dp)){
            Text(t("Маршрут и DNS проверены","Route and DNS checked")+"  ·  HTTPS "+(s.time ?: "—")+" ms",color=Good)
            Text(s.protocol+"    ↓ "+bytes(s.down)+"/s   ↑ "+bytes(s.up)+"/s")
            Text(t("Трафик","Traffic")+"    ↓ "+bytes(s.rx)+"   ↑ "+bytes(s.tx))
            Info(if(v.num("mode")==0)t("Полный туннель","Full tunnel") else t("Проверен маршрут WOOMI в правилах приложений","Checked WOOMI's route in the VPN app list"))
        }},
        dismissButton={TextButton({totals=false}){Text(t("Закрыть","Close"))}},
        confirmButton={TextButton({totals=false;m.show(Page.DATA)}){Text(t("Статистика","Statistics"))}})
}

@Composable
private fun StatusLock(on:Boolean,tint:Color){
    Canvas(Modifier.size(28.dp,31.dp)){
        val u=size.width/28
        val pen=Stroke(2.55f*u,cap=StrokeCap.Round,join=StrokeJoin.Round)
        drawRoundRect(tint,Offset(3*u,12*u),Size(22*u,16.8f*u),CornerRadius(3.8f*u),style=pen)
        drawArc(tint,180f,180f,false,Offset(6.7f*u,2*u),Size(14.6f*u,14.6f*u),style=pen)
        if(on){
            listOf(6.7f,21.3f).forEach{x->drawLine(tint,Offset(x*u,9*u),Offset(x*u,12*u),pen.width)}
            drawPath(Path().apply{moveTo(9*u,20*u);lineTo(13*u,23.5f*u);lineTo(19*u,17*u)},tint,style=pen)
        }else drawCircle(tint,2.2f*u,Offset(14*u,20*u))
    }
}

@Composable
internal fun PulseSwitch(label:String,on:Boolean,waiting:Boolean,compact:Boolean,enabled:Boolean,click:()->Unit){
    val interaction=remember{MutableInteractionSource()}
    val pressed by interaction.collectIsPressedAsState()
    val scale=animateFloatAsState(if(pressed).976f else 1f,tween(150),label="press")
    val origin=if(on)1f else 0f
    var drag by remember(on,waiting,enabled){mutableStateOf<Float?>(null)}
    val resting=if(waiting)0f else origin
    val track=animateFloatAsState(drag?:resting,spring(dampingRatio=.92f,stiffness=275f),label="orbit")
    val currentClick by rememberUpdatedState(click)
    val description=if(waiting)t("Отменить подключение","Cancel connection") else label
    val h=if(compact)60.dp else 68.dp
    val glow by animateColorAsState(when{on->Mint;waiting->Lavender;else->Color(0xFFFF772F)},tween(420),label="power glow")
    val bg by animateColorAsState(when{on->Color(0xFF203443);waiting->Color(0xFF352656);else->Color(0xFFFFCE96)},tween(420),label="dawn")
    val end by animateColorAsState(when{on->Color(0xFF145F60);waiting->Color(0xFF4F3671);else->Color(0xFFFF6023)},tween(420),label="dusk")
    val ink=if(on || waiting)Color.White else Color(0xFF210E1E)
    val strength by animateFloatAsState(if(pressed || drag!=null).68f else if(on).31f else .42f,tween(220),label="halo")
    Box(Modifier.fillMaxWidth().height(h).graphicsLayer{scaleX=scale.value;scaleY=scale.value}
        .halo(glow,18.dp,strength).clip(CircleShape)
        .background(Brush.linearGradient(listOf(bg,lerp(bg,end,.58f),end)))
        .drawWithCache{
            val polish=Brush.verticalGradient(listOf(Color.White.copy(.22f),Color.Transparent,Color.Black.copy(.10f)))
            val u=size.height
            val r=u*.5f
            val reach=size.width-u
            val rays=Brush.radialGradient(listOf(Color.White.copy(.69f),glow.copy(.18f),glow.copy(0f)),Offset.Zero,u*1.85f)
            val pen=Stroke(2.85.dp.toPx(),cap=StrokeCap.Round,join=StrokeJoin.Round)
            val arrows=Path().apply{moveTo(-.043f*u,-.107f*u);lineTo(.043f*u,0f);lineTo(-.043f*u,.107f*u)}
            val orbit=Path().apply{moveTo(0f,u*.66f);cubicTo(u*1.25f,-.48f*u,size.width-u*.6f,1.61f*u,size.width,.43f*u)}
            onDrawBehind{
                val x=r+reach*(drag?:track.value)
                drawRect(polish)
                drawPath(orbit,Color.White.copy(.20f),style=Stroke(1.dp.toPx()))
                drawContext.canvas.save()
                drawContext.canvas.translate(x,r)
                drawCircle(rays,u*1.85f,Offset.Zero)
                drawContext.canvas.restore()
                if(!waiting){
                    val sign=if(on)-1f else 1f
                    val travel=abs((drag?:track.value)-origin)
                    for(i in 0..2){
                        val cx=(if(on)0f else size.width)-sign*u*(.86f-.153f*i)
                        drawContext.canvas.save()
                        drawContext.canvas.translate(cx,r)
                        drawContext.canvas.scale(sign,1f)
                        drawPath(arrows,ink.copy((.23f+i*.28f)*(1f-travel).coerceIn(0f,1f)),style=pen)
                        drawContext.canvas.restore()
                    }
                }
            }
        }
        .border(1.25.dp,Brush.linearGradient(listOf(Color.White.copy(.84f),glow.copy(.7f),Color.White.copy(.48f))),CircleShape)
        .semantics{stateDescription=description}
        .pointerInput(on,waiting,enabled){
            if(enabled && !waiting){
                val range=(size.width-h.toPx()).coerceAtLeast(1f)
                try {
                    detectHorizontalDragGestures(
                        onDragStart={drag=origin},onDragCancel={drag=null},
                        onDragEnd={
                            val accepted=commitSwipe(on,drag?:origin)
                            drag=null
                            if(accepted)currentClick()
                        }
                    ){event,dx->
                        event.consume()
                        drag=((drag?:origin)+dx/range).coerceIn(0f,1f)
                    }
                }finally{drag=null}
            }
        }.clickable(interactionSource=interaction,indication=null,enabled=enabled,role=Role.Button,onClickLabel=description,onClick=click),
        contentAlignment=Alignment.Center){
        // Let the label clear the moving satellite before it reaches the lettering.
        val gap=if(waiting)8.dp else h+3.dp
        Fit(label,if(compact)19 else 21,Modifier.fillMaxWidth().padding(start=if(waiting)h else gap,end=gap)
            .graphicsLayer{
                alpha=if(waiting)1f else (1f-abs((drag?:track.value)-origin)*4.8f).coerceIn(0f,1f)
            },ink,min=12,align=TextAlign.Center)
        Box(Modifier.fillMaxSize().graphicsLayer {
            val pos=if(waiting)0f else (drag?:track.value)
            translationX=(size.width-size.height)*pos
        }.padding(5.dp),contentAlignment=Alignment.CenterStart){
            Box(Modifier.size(h-10.dp).background(Brush.linearGradient(listOf(Color(0xFF392544),Color(0xFF0E0B1B))),CircleShape)
                .border(1.35.dp,Brush.linearGradient(listOf(Color.White,glow,glow.copy(.29f))),CircleShape),
                contentAlignment=Alignment.Center){
                if(waiting){
                    CircularProgressIndicator(Modifier.fillMaxSize().padding(4.dp),color=glow,strokeWidth=2.dp)
                    Icon(Icons.Rounded.Close,null,Modifier.size(24.dp),tint=Color.White)
                }else{
                    Canvas(Modifier.fillMaxSize()){
                        val r=size.width*.5f
                        drawCircle(Brush.radialGradient(listOf(glow.copy(.37f),Color.Transparent),center,r))
                        drawArc(glow.copy(.67f),105f,128f,false,Offset(.11f*r,.11f*r),Size(1.78f*r,1.78f*r),style=Stroke(1.dp.toPx()))
                        val c=Offset(r*1.62f,r*.37f)
                        drawCircle(glow,.114f*r,c)
                        drawCircle(Color.White,.054f*r,c)
                    }
                    Icon(Icons.Rounded.PowerSettingsNew,null,Modifier.size(h*.46f),tint=if(on)Mint else Color(0xFFFFBB7D))
                }
            }
        }
    }
}
