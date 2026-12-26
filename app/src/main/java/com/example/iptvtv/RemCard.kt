package com.example.iptvtv

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import androidx.compose.ui.graphics.toArgb

// Rappel d'un programme quand on est dans une autre app : une petite carte par-dessus, quelques secondes. Elle ne prend jamais la
// télécommande. En ouvrant Elite TV, le rappel habituel attend, « Watch » déjà choisi.
// Une alarme la prévient même si l'app est fermée ; la Shield n'est jamais réveillée pour ça.
object RemCard {
    const val ACTION = "com.example.iptvtv.REM_DUE"
    val LEADS = listOf(1, 5, 10)
    // L'app vient de revenir à l'écran : le rappel est regardé tout de suite.
    @Volatile var back = false
    private val main = Handler(Looper.getMainLooper())
    private var box: View? = null

    private fun sp(c: Context) = c.getSharedPreferences("remcard", 0)
    private fun ids(c: Context, k: String): Set<String> = sp(c).getStringSet(k, emptySet()) ?: emptySet()

    // Heure du rappel. Demandé trop tard pour l'avance choisie : une minute avant (sinon il s'affichait aussitôt).
    fun at(c: Context, r: Rec, lead: Int): Long = r.start - (if (r.id in ids(c, "late")) 1 else lead) * 60000L
    fun asked(c: Context, id: String, start: Long, lead: Int) {
        val late = System.currentTimeMillis() > start - lead * 60000L
        val s = ids(c, "late")
        if (late != (id in s)) sp(c).edit().putStringSet("late", if (late) s + id else s - id).apply()
    }

    // Une seule alarme, pour le prochain rappel pas encore montré.
    fun plan(c: Context, recs: List<Rec>, wait: Long = 3000L) {
        try {
            val now = System.currentTimeMillis()
            val rems = recs.filter { it.kind == "rem" && it.state == "scheduled" }
            val known = rems.map { it.id }.toSet()
            for (k in listOf("seen", "late")) ids(c, k).let { s -> if (s.any { it !in known }) sp(c).edit().putStringSet(k, s intersect known).apply() }
            val seen = ids(c, "seen")
            val cfg = loadCfg(c)
            val next = if (!cfg.remOn) null else rems.filter { it.id !in seen && it.stop > now }.minOfOrNull { at(c, it, cfg.remLead) }
            val app = c.applicationContext
            val am = app.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            val pi = PendingIntent.getBroadcast(app, 7, Intent(app, RecWake::class.java).setAction(ACTION), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            if (next == null) { am.cancel(pi); return }
            // RTC sans réveil : en veille, l'alarme attend que l'appareil soit rallumé.
            val t = next.coerceAtLeast(now + wait)
            try { am.setExact(AlarmManager.RTC, t, pi) } catch (e: SecurityException) { am.set(AlarmManager.RTC, t, pi) }
        } catch (e: Exception) { }
    }

    // L'alarme sonne. (fil principal)
    fun due(c: Context) {
        val recs = loadRecs(c)
        // App à l'écran : son propre rappel s'affiche. Écran éteint : on regarde de nouveau dans une minute, sans réveiller la Shield.
        if (RecService.seen || !(c.getSystemService(Context.POWER_SERVICE) as PowerManager).isInteractive) { plan(c, recs, 60_000L); return }
        val cfg = loadCfg(c)
        val now = System.currentTimeMillis()
        val l = recs.filter { it.kind == "rem" && it.state == "scheduled" && it.id !in ids(c, "seen") && now < it.stop && now >= at(c, it, cfg.remLead) - 2000L }.sortedBy { it.start }
        if (l.isNotEmpty()) {
            sp(c).edit().putStringSet("seen", ids(c, "seen") + l.map { it.id }).apply()
            if (Settings.canDrawOverlays(c)) show(c.applicationContext, l, cfg)
        }
        plan(c, recs)
    }

    fun hide() {
        main.removeCallbacksAndMessages(null)
        box?.let { try { (it.context.getSystemService(Context.WINDOW_SERVICE) as WindowManager).removeViewImmediate(it) } catch (e: Exception) { } }
        box = null
    }

    private fun show(c: Context, l: List<Rec>, cfg: Cfg) {
        hide()
        try {
            Th.load(c); Lang.load(c); Lock.load(c)
            val r = l.first()
            // Chaîne verrouillée (ou impossible à vérifier, app fermée) : ni titre ni chaîne.
            val cat = AppMem.channels.firstOrNull { it.id == r.chId }?.cat
            val shy = Lock.on && cfg.lockCats.isNotEmpty() && (cat == null || cat in cfg.lockCats || cfg.ov[r.chId]?.cat.orEmpty() in cfg.lockCats)
            val d = c.resources.displayMetrics.density
            fun dp(v: Int) = (v * d).toInt()
            fun line(t: String, size: Float, col: Int, bold: Boolean, top: Int = 0) = TextView(c).apply {
                text = t; textSize = size; setTextColor(col); maxLines = if (bold && size > 15f) 2 else 1; ellipsize = TextUtils.TruncateAt.END
                if (bold) setTypeface(Typeface.DEFAULT_BOLD); setPadding(0, dp(top), 0, 0)
            }
            val left = ((r.start - System.currentTimeMillis() + 30000L) / 60000L).toInt()
            val whenTxt = if (left > 0) tr("in $left min") else if (left > -1) tr("Starts now") else tr("Started ${-left} min ago")
            val b = LinearLayout(c).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(16), dp(12), dp(16), dp(13))
                background = GradientDrawable().apply { setColor(if (Th.sapphire) Th.night(235).toArgb() else Color.argb(235, 14, 16, 20)); cornerRadius = 14 * d; setStroke(dp(1).coerceAtLeast(1), Color.argb(90, 255, 255, 255)) }
                addView(line(tr("Reminder"), 13f, Th.sel.toArgb(), true))
                if (!shy) {
                    addView(line(r.title, 17f, Color.WHITE, true, 2))
                    addView(line(niceName(r.chName) + " · " + whenTxt + (if (l.size > 1) "  +${l.size - 1}" else ""), 13f, Color.rgb(200, 203, 210), false, 2))
                } else addView(line(whenTxt.replaceFirstChar { it.uppercase() }, 17f, Color.WHITE, true, 2))
                addView(line(tr("Open Elite TV to watch"), 12f, Color.rgb(165, 169, 178), false, 6))
            }
            val p = WindowManager.LayoutParams(
                dp(320), WindowManager.LayoutParams.WRAP_CONTENT,
                @Suppress("DEPRECATION") if (Build.VERSION.SDK_INT >= 26) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY else WindowManager.LayoutParams.TYPE_PHONE,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
                PixelFormat.TRANSLUCENT
            ).apply { gravity = Gravity.TOP or Gravity.END; x = dp(24); y = dp(24) }      // en haut : la mini TV est en bas
            b.alpha = 0f
            (c.getSystemService(Context.WINDOW_SERVICE) as WindowManager).addView(b, p)
            box = b
            b.animate().alpha(1f).setDuration(250).start()
            main.postDelayed({ box?.animate()?.alpha(0f)?.setDuration(300)?.withEndAction { hide() }?.start() }, 20_000L)
        } catch (e: Exception) { box = null }
    }
}
