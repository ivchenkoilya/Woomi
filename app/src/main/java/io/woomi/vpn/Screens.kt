package io.woomi.vpn

import android.content.*
import android.net.Uri
import android.os.SystemClock
import android.view.HapticFeedbackConstants
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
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
val Orange = Color(0xFFFF602B)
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
    val theme = v.num("theme")
    val dark = theme == 2 || theme == 3 || (theme == 0 && isSystemInDarkTheme())
    val bg = if (theme == 3) Color.Black else if (dark) Color(0xFF211D1B) else Color(0xFFFFD1B7)
    val color = if (dark) Paper else Ink
    val colors =
        if (dark)
            darkColorScheme(
                background = bg,
                surface = Color(0xFF332C28),
                onBackground = color,
                onSurface = color,
                primary = Color(0xFFFF9966),
                onPrimary = Ink,
            )
        else
            lightColorScheme(
                background = bg,
                surface = Color(0xFFFFF5EB),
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
    SideEffect {
        WindowCompat.getInsetsController(a.window, a.window.decorView).apply {
            isAppearanceLightStatusBars = !dark
            isAppearanceLightNavigationBars = !dark
        }
        if (
            m.page in listOf(Page.ADD, Page.DATA, Page.APPS, Page.NETWORK, Page.PROFILE) ||
                v.yes("lock") ||
                s.phase.busy() ||
                v.list().isNotEmpty()
        )
            a.window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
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
                    .background(
                        if (dark) Brush.verticalGradient(listOf(bg, bg))
                        else
                            Brush.verticalGradient(listOf(Color(0xFFFFE6D0), bg, Color(0xFFFFBC92)))
                    )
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
                        Page.HOME -> Home(s, change)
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
            "consent" ->
                t(
                    "WOOMI направит выбранный трафик через твой сервер WireGuard. В режиме «Все» это весь интернет-трафик, кроме явных исключений. Для проверки через VPN отправляем HTTPS-запросы Google или Cloudflare. Проверку IP через ipify можно включить отдельно. VPNBook сохраняет исходный IP и время подключения до недели. Не используй тестовые узлы для конфиденциальных данных.",
                    "WOOMI routes selected traffic through your WireGuard provider. All mode routes internet traffic except explicit exclusions. Checks use Google or Cloudflare HTTPS over the VPN. Optional IP checks use ipify. VPNBook retains your IP and connection time for up to a week. Avoid sensitive data on test nodes.",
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
                        v.put("disclosure", true)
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
    val active = s.phase.busy()
    val on = s.phase == Phase.ONLINE
    var tick by remember { mutableLongStateOf(0L) }
    LaunchedEffect(s.resumeAt) {
        while (s.resumeAt > 0) {
            tick = System.currentTimeMillis()
            delay(1000)
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val compact = maxHeight < 660.dp
        Column(
            Modifier.fillMaxSize().padding(horizontal = 22.dp).padding(top = 8.dp, bottom = 10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Logo()
                Spacer(Modifier.weight(1f))
                CircleIcon(Icons.Rounded.PersonOutline, t("Профиль", "Profile")) {
                    m.show(Page.PROFILE)
                }
                Spacer(Modifier.width(9.dp))
                CircleIcon(Icons.Rounded.Tune, t("Настройки", "Settings")) { m.show(Page.SETTINGS) }
            }
            Spacer(Modifier.height(if (compact) 8.dp else 22.dp))
            Text(
                s.phase.label(v.ru),
                fontFamily = Heavy,
                fontWeight = FontWeight.Black,
                fontSize = if (compact) 32.sp else 39.sp,
                lineHeight = 43.sp,
                letterSpacing = (-1.5).sp,
                color = fg,
                maxLines = 2,
            )
            val sub =
                when (s.phase) {
                    Phase.ONLINE ->
                        elapsed((SystemClock.elapsedRealtime() - s.since).coerceAtLeast(0) / 1000) +
                            "   ·   ↓ " +
                            bytes(s.down) +
                            "/s   ↑ " +
                            bytes(s.up) +
                            "/s"
                    Phase.OFF ->
                        if (p == null)
                            t(
                                "Выбери сервер для первого подключения",
                                "Choose a server to get started",
                            )
                        else t("Потяни за шнурки, чтобы подключиться", "Pull the cords to connect")
                    Phase.PAUSED -> elapsed(((s.resumeAt - tick) / 1000).coerceIn(0, 3600))
                    Phase.FAILED ->
                        when (s.reason) {
                            "permission",
                            "revoked" ->
                                t(
                                    "Проверь разрешение VPN в Android",
                                    "Check VPN permission in Android",
                                )
                            "timeout" -> t("Сервер не ответил", "Server timed out")
                            else ->
                                t("Проверь профиль и настройки", "Check the profile and settings")
                        }
                    Phase.WAITING -> t("Ожидаем подходящую сеть", "Waiting for an eligible network")
                    Phase.LIMITED -> t("Только маршруты профиля", "Profile routes only")
                    Phase.LOST ->
                        t("Связь не подтверждена · повторяем", "No confirmation · retrying")
                    else -> t("Ждём ответа сервера…", "Waiting for the server…")
                }
            Text(sub, color = soft, fontSize = 14.sp, lineHeight = 18.sp, maxLines = 2)
            Pet(s, Modifier.fillMaxWidth().weight(1f), { m.show(Page.DATA) }) { a.toggle() }
            Row(
                Modifier.fillMaxWidth()
                    .clip(rounded(23))
                    .background(panel.copy(.79f))
                    .clickable { m.show(Page.NODES) }
                    .padding(15.dp, 13.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Rounded.Public, null, tint = fg, modifier = Modifier.size(26.dp))
                Spacer(Modifier.width(10.dp))
                Text(
                    p?.title(v) ?: t("Выбрать сервер", "Choose server"),
                    Modifier.weight(1f),
                    fontFamily = Heavy,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Black,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                s.time?.takeIf { on }?.let { Text("$it ms", color = soft, fontSize = 13.sp) }
                Icon(Icons.Rounded.ChevronRight, null, tint = fg)
            }
            Spacer(Modifier.height(12.dp))
            Action(
                when {
                    s.phase == Phase.PAUSED -> t("Продолжить", "Resume")
                    active -> t("Отключить", "Disconnect")
                    else -> t("Подключить", "Connect")
                }
            ) {
                a.toggle()
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                TextButton(onClick = { m.show(Page.APPS) }) {
                    Icon(Icons.Rounded.Apps, null, Modifier.size(19.dp), tint = fg)
                    Text(t(" Приложения", " Apps"), color = fg)
                }
                TextButton(onClick = { m.show(Page.DATA) }) {
                    Icon(Icons.Rounded.Insights, null, Modifier.size(19.dp), tint = fg)
                    Text(t(" Статистика", " Statistics"), color = fg)
                }
            }
        }
    }
}
