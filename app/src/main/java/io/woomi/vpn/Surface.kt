package io.woomi.vpn

import android.app.*
import android.appwidget.*
import android.content.*
import android.graphics.*
import android.os.Build
import android.service.quicksettings.*
import android.widget.RemoteViews

fun toggleToken(c: Context): String =
    c.vault.str("nonce").ifEmpty {
        java.util.UUID.randomUUID().toString().also { c.vault.put("nonce", it) }
    }

private fun Context.open(action: String) =
    PendingIntent.getActivity(
        this,
        action.hashCode(),
        Intent(this, MainActivity::class.java)
            .setAction(action)
            .putExtra("token", toggleToken(this))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

private fun Context.task(action: String) =
    PendingIntent.getService(
        this,
        action.hashCode(),
        Intent(this, Control::class.java).setAction(action),
        PendingIntent.FLAG_IMMUTABLE,
    )

fun Context.note(s: Live): Notification {
    val v = vault
    val b =
        Notification.Builder(this, "tunnel")
            .setSmallIcon(R.drawable.eyes)
            .setCategory(Notification.CATEGORY_SERVICE)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setVisibility(Notification.VISIBILITY_SECRET)
            .setContentTitle("WOOMI · " + s.phase.label(v.ru))
            .setContentText(v.selected()?.title(v))
            .setContentIntent(open("home"))
            .addAction(
                Notification.Action.Builder(
                        null as android.graphics.drawable.Icon?,
                        v.t("Отключить", "Stop"),
                        task("stop"),
                    )
                    .build()
            )
            .addAction(
                Notification.Action.Builder(
                        null as android.graphics.drawable.Icon?,
                        v.t("Перезапуск", "Retry"),
                        task("restart"),
                    )
                    .build()
            )
    if (s.phase == Phase.ONLINE)
        b.setUsesChronometer(true)
            .setWhen(
                System.currentTimeMillis() - android.os.SystemClock.elapsedRealtime() + s.since
            )
    return b.build()
}

fun Profile.title(v: Vault) =
    book?.let { it.flag + " " + v.t(it.ru, it.en) + " · " + host.substringBefore(".").uppercase() }
        ?: name

class Quick : TileService() {
    override fun onStartListening() {
        super.onStartListening()
        val p = state.value.phase
        val tile = qsTile ?: return
        tile.state = if (p == Phase.ONLINE) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.subtitle = p.label(vault.ru)
        tile.updateTile()
    }

    @Suppress("DEPRECATION")
    override fun onClick() {
        if (Build.VERSION.SDK_INT >= 34) startActivityAndCollapse(open("toggle"))
        else
            startActivityAndCollapse(
                Intent(this, MainActivity::class.java)
                    .setAction("toggle")
                    .putExtra("token", toggleToken(this))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
    }
}

open class Small : AppWidgetProvider() {
    override fun onUpdate(c: Context, m: AppWidgetManager, ids: IntArray) {
        c.surfaces(state.value)
    }
}

class Wide : Small()

fun Context.surfaces(s: Live) {
    runCatching { TileService.requestListeningState(this, ComponentName(this, Quick::class.java)) }
    val mgr = AppWidgetManager.getInstance(this)
    for (type in listOf(Small::class.java, Wide::class.java)) {
        val ids = mgr.getAppWidgetIds(ComponentName(this, type))
        if (ids.isEmpty()) continue
        val wide = type == Wide::class.java
        val bmp =
            BitmapFactory.decodeResource(
                resources,
                R.drawable.states,
                BitmapFactory.Options().apply { inSampleSize = 4 },
            )
        val i =
            when (s.phase) {
                Phase.ONLINE -> 2
                Phase.FAILED,
                Phase.LOST -> 3
                Phase.STARTING,
                Phase.CHECKING -> 1
                else -> 0
            }
        val sprite = Bitmap.createBitmap(bmp, i % 2 * 192, i / 2 * 192, 192, 192)
        val r = RemoteViews(packageName, R.layout.pet)
        r.setImageViewBitmap(R.id.figure, sprite)
        r.setTextViewText(
            R.id.label,
            if (wide && s.phase == Phase.ONLINE) vault.selected()?.title(vault)
            else s.phase.label(vault.ru),
        )
        if (wide && s.phase == Phase.ONLINE) {
            r.setViewVisibility(R.id.timer, 0)
            r.setChronometer(R.id.timer, s.since, null, true)
        } else r.setViewVisibility(R.id.timer, 8)
        r.setOnClickPendingIntent(R.id.panel, open("toggle"))
        mgr.updateAppWidget(ids, r)
    }
}
