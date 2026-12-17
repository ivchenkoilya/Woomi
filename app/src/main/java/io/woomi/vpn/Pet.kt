package io.woomi.vpn

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.hardware.*
import android.media.*
import android.os.SystemClock
import android.view.HapticFeedbackConstants
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.platform.*
import androidx.compose.ui.unit.*
import androidx.lifecycle.*
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlin.math.*
import kotlin.random.Random
import kotlinx.coroutines.*

class Feedback(val ctx: Context) {
    private val pool =
        SoundPool.Builder()
            .setMaxStreams(3)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
            )
            .build()
    private val sounds =
        listOf(R.raw.tick, R.raw.rustle, R.raw.tuck, R.raw.untie, R.raw.pop).map {
            pool.load(ctx, it, 1)
        }

    fun play(index: Int) {
        val v = ctx.vault
        if (!v.yes("sound", true)) return
        val volume = v.num("volume", 40) / 100f
        pool.play(sounds[index], volume, volume, 1, 0, 1f)
    }

    fun close() = pool.release()
}

val LocalSounds = staticCompositionLocalOf<Feedback> { error("No sound context") }

// Decode original sheets once, composite peach studio backdrop against the current theme.
object Frames {
    private val cache = mutableMapOf<Int, ImageBitmap>()

    @Synchronized
    fun load(c: Context, id: Int): ImageBitmap =
        cache.getOrPut(id) {
            val res =
                when (id) {
                    in 0..3 -> R.drawable.states
                    in 4..7 -> R.drawable.reactions
                    8 -> R.drawable.woomi
                    else -> R.drawable.turn
                }
            val src =
                BitmapFactory.decodeResource(
                    c.resources,
                    res,
                    BitmapFactory.Options().apply { inSampleSize = if (id == 8) 2 else 1 },
                )
            val bmp =
                when (id) {
                    8 -> src
                    9 -> Bitmap.createBitmap(src, 760, 135, 380, 590)
                    else -> Bitmap.createBitmap(src, id % 2 * 768, id % 4 / 2 * 768, 768, 768)
                }
            val w = bmp.width
            val h = bmp.height
            val data = IntArray(w * h)
            bmp.getPixels(data, 0, w, 0, 0, w, h)
            for (i in data.indices) {
                if (id == 0 && i % w > 709) {
                    data[i] = 0
                    continue
                }
                val p = data[i]
                val r = (p shr 16) and 255
                val g = (p shr 8) and 255
                val b = p and 255
                val d = maxOf(255 - r, abs(g - 199), abs(b - 169), abs(g - b - 30))
                val alpha = ((d - 16) * 255 / 39).coerceIn(0, 255)
                data[i] = (p and 0xffffff) or (alpha shl 24)
            }
            Bitmap.createBitmap(data, w, h, Bitmap.Config.ARGB_8888).asImageBitmap()
        }
}

@Composable
fun Pet(s: Live, modifier: Modifier, onSwipe: () -> Unit, toggle: () -> Unit) {
    LocalRevision.current
    val a = LocalContext.current
    val v = a.vault
    val lifecycle = LocalLifecycleOwner.current
    val view = LocalView.current
    val sounds = LocalSounds.current
    val effects = v.num("fx", 2)
    val motion =
        effects > 0 &&
            ValueAnimator.areAnimatorsEnabled() &&
            !a.getSystemService(android.os.PowerManager::class.java).isPowerSaveMode
    var clock by remember { mutableLongStateOf(0L) }
    var pose by remember { mutableIntStateOf(if (motion) 4 else 0) }
    var lastTouch by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    var lastTap by remember { mutableLongStateOf(0L) }
    var pull by remember { mutableFloatStateOf(0f) }
    var gaze by remember { mutableStateOf(Offset.Zero) }
    var tilt by remember { mutableFloatStateOf(0f) }
    var jumps by remember { mutableIntStateOf(0) }
    val bounce = remember { Animatable(0f) }
    val random = remember { List(84) { Offset(Random.nextFloat(), Random.nextFloat()) } }
    val imageCache = remember { mutableStateMapOf<Int, ImageBitmap>() }
    val profile = v.str("selected")
    var was by remember { mutableStateOf(profile) }
    LaunchedEffect(profile) {
        if (was != profile && motion && s.phase == Phase.OFF) {
            pose = 9
            lastTouch = SystemClock.elapsedRealtime()
        }
        was = profile
    }
    val idle = s.phase == Phase.OFF
    val connected = s.phase == Phase.ONLINE
    val limit =
        when (effects) {
            0 -> 0
            1 -> 16
            2 -> 38
            else -> 84
        }
    val closed =
        when (s.phase) {
            Phase.ONLINE -> 2
            Phase.FAILED,
            Phase.LOST -> 3
            Phase.PAUSED,
            Phase.WAITING -> 7
            Phase.LIMITED,
            Phase.CHECKING,
            Phase.STARTING -> 1
            else -> 0
        }
    val frame = if (idle) if (pull > 0.26f) 1 else pose else closed
    LaunchedEffect(Unit) {
        for (i in listOf(frame, 0, 1, 2, 3, 8, 7, 5, 6, 9, 4).distinct()) imageCache[i] =
            withContext(Dispatchers.Default) { Frames.load(a, i) }
    }
    LaunchedEffect(motion, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            if (motion) {
                lastTouch = SystemClock.elapsedRealtime()
                while (isActive) {
                    withFrameMillis { clock = it % 120000L }
                    if (effects == 1) delay(36)
                }
            }
        }
    }
    DisposableEffect(lifecycle, motion, v.yes("tilt", true)) {
        val m = a.getSystemService(SensorManager::class.java)
        val listener =
            object : SensorEventListener {
                override fun onSensorChanged(e: SensorEvent) {
                    tilt = tilt * 0.85f + 0.15f * (-e.values[0] / 5).coerceIn(-1f, 1f)
                }

                override fun onAccuracyChanged(s: Sensor?, i: Int) {}
            }
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME && motion && v.yes("tilt", true))
                m.registerListener(
                    listener,
                    m.getDefaultSensor(Sensor.TYPE_ACCELEROMETER),
                    SensorManager.SENSOR_DELAY_UI,
                )
            if (event == Lifecycle.Event.ON_PAUSE) m.unregisterListener(listener)
        }
        lifecycle.lifecycle.addObserver(observer)
        onDispose {
            lifecycle.lifecycle.removeObserver(observer)
            m.unregisterListener(listener)
        }
    }
    LaunchedEffect(lastTouch, idle, motion) {
        if (!motion || !idle) {
            pose = 0
            return@LaunchedEffect
        }
        delay(if (pose == 7) 4000 else 1350)
        pose = 0
        gaze = Offset.Zero
        delay(7000)
        pose = 8
        delay(1900)
        pose = 0
        delay(6500)
        pose = 5
        delay(2900)
        pose = 0
        delay(18000)
        pose = 7
    }
    LaunchedEffect(jumps) {
        if (jumps > 0 && motion) {
            bounce.snapTo(1f)
            bounce.animateTo(0f, spring(0.38f, 250f))
        }
    }
    val drag by animateFloatAsState(pull, spring(0.68f, 540f), label = "cord")
    val glow by animateFloatAsState(if (connected) 1f else 0f, tween(700), label = "glow")
    val latestToggle by rememberUpdatedState(toggle)
    val latestSwipe by rememberUpdatedState(onSwipe)
    fun tapSound(idx: Int) {
        sounds.play(idx)
        if (v.yes("haptic", true)) view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
    }
    Box(
        modifier.pointerInput(s.phase) {
            awaitEachGesture {
                val d = awaitFirstDown(requireUnconsumed = false)
                val start = d.position
                val x = (start.x - size.width / 2f) / min(size.width, size.height) + 0.5f
                val y = start.y / size.height
                val cord = x in 0.32f..0.68f && y in 0.42f..0.88f && idle
                if (idle) {
                    pose = 0
                    lastTouch = SystemClock.elapsedRealtime()
                }
                var delta = Offset.Zero
                var committed = false
                var released = false
                while (true) {
                    val p = awaitPointerEvent().changes.firstOrNull { it.id == d.id } ?: break
                    if (!p.pressed) {
                        released = p.changedToUpIgnoreConsumed()
                        break
                    }
                    delta = p.position - start
                    gaze =
                        Offset(
                            (p.position.x / size.width - 0.5f) * 2,
                            (p.position.y / size.height - 0.4f) * 2,
                        )
                    if (cord) {
                        pull = (max(abs(delta.x), delta.y) / (size.height * 0.25f)).coerceIn(0f, 1f)
                        if (pull >= 0.94f && !committed) {
                            committed = true
                            tapSound(1)
                        }
                    }
                    p.consume()
                }
                val now = SystemClock.elapsedRealtime()
                when {
                    !released -> Unit
                    cord && committed && pull > 0.8f -> latestToggle()
                    delta.y < -size.height * 0.23f -> latestSwipe()
                    connected && x in 0.3f..0.7f && y in 0.32f..0.61f && delta.getDistance() < 32 ->
                        latestToggle()
                    idle -> {
                        pose =
                            when {
                                now - d.uptimeMillis > 650L -> 7
                                now - lastTap < 450L -> 6
                                y < 0.38f && delta.getDistance() > 35 -> 5
                                y < 0.38f -> 8
                                else -> 0
                            }
                        tapSound(4)
                        jumps++
                        lastTap = now
                        lastTouch = now
                    }
                }
                pull = 0f
            }
        },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val t = clock / 1000f
            drawCircle(
                Brush.radialGradient(
                    listOf(
                        Color(0xffff7438).copy(alpha = 0.17f + glow * 0.21f + drag * 0.1f),
                        Color.Transparent,
                    ),
                    center,
                    size.minDimension * 0.53f,
                ),
                size.minDimension * 0.54f,
            )
            if (motion)
                repeat(limit) { i ->
                    val k = random[i]
                    val f = (k.y + t * (0.024f + i % 3 * 0.009333333f)) % 1f
                    val point =
                        Offset(
                            k.x * size.width +
                                sin(t * 1.1f + i) * 11.dp.toPx() +
                                tilt * 7.dp.toPx(),
                            size.height * (1 - f),
                        )
                    val at = point + (center - point) * (0.6f * drag + 0.12f * glow)
                    val color =
                        (if (i % 3 == 0) Color(0xFFFF792F) else Color(0xFFFFF4D6)).copy(
                            alpha = sin(f * 3.14159f) * 0.7f
                        )
                    val r = (0.8f + i % 4 * 0.45f).dp.toPx()
                    if (i % 7 == 0) {
                        drawLine(color, at - Offset(r * 2, 0f), at + Offset(r * 2, 0f), r * 0.7f)
                        drawLine(color, at - Offset(0f, r * 2), at + Offset(0f, r * 2), r * 0.7f)
                    } else drawCircle(color, r, at)
                }
        }
        Crossfade(frame, animationSpec = tween(if (motion) 190 else 0), label = "pose") { i ->
            val bitmap = imageCache[i]
            Canvas(Modifier.fillMaxSize()) {
                if (bitmap == null) return@Canvas
                val t = clock / 1000f
                val breath = if (motion) sin(t * 2.35f) * 0.009f else 0f
                val side =
                    min(size.width * (if (i == 0 || i == 2) 1.14f else 0.98f), size.height * 0.98f)
                val h = side * (1 + breath - drag * 0.05f)
                val w = h * bitmap.width / bitmap.height
                val origin =
                    Offset(
                        center.x - w / 2 + tilt * side * 0.021f,
                        (size.height - h) * 0.63f - side * 0.09f * bounce.value,
                    )
                translate(origin.x, origin.y) {
                    rotate(
                        tilt * 2f + if (i == 4) sin(t * 11) * 4 else 0f,
                        Offset(w / 2, h * 0.85f),
                    ) {
                        drawImage(
                            bitmap,
                            dstSize = IntSize(w.toInt(), h.toInt()),
                            filterQuality = FilterQuality.Medium,
                        )
                        if (i == 0 && motion) {
                            val blink =
                                (((t + 1.23f) % 4.7f) - 0.09f).let {
                                    (1 - abs(it) / 0.09f).coerceAtLeast(0f)
                                }
                            for (x in listOf(0.470f, 0.574f)) {
                                val pupil = Offset(w * x, h * 0.38f)
                                val off =
                                    Offset(
                                        (gaze.x + sin(t * 1.7f) * 0.33f) * w * 0.015f,
                                        gaze.y * h * 0.011f,
                                    )
                                clipRect(
                                    pupil.x - 0.033f * w,
                                    pupil.y - 0.042f * h,
                                    pupil.x + 0.033f * w,
                                    pupil.y + 0.042f * h,
                                ) {
                                    translate(off.x * .65f, off.y * .7f) {
                                        drawImage(
                                            bitmap,
                                            dstSize = IntSize(w.toInt(), h.toInt()),
                                            filterQuality = FilterQuality.Medium,
                                        )
                                    }
                                }
                                if (blink > 0f)
                                    drawOval(
                                        Color(0xff20120c),
                                        pupil - Offset(0.056f * w, 0.064f * h * blink),
                                        Size(0.112f * w, 0.128f * h * blink),
                                    )
                            }
                        }
                        if (i == 1 && pull > 0.2f) {
                            for (sign in listOf(-1f, 1f)) {
                                val end = Offset(w * (0.46f + 0.434f * sign), h * 0.55f)
                                val hand = end + Offset(sign * w * 0.03f * drag, h * 0.09f * drag)
                                drawLine(Color(0xffffe2bc), end, hand, w * 0.018f, StrokeCap.Round)
                                drawCircle(Color(0xff211512), w * 0.043f, hand)
                            }
                        }
                    }
                }
            }
        }
    }
}
