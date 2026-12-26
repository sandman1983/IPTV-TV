package com.example.iptvtv

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.PowerManager

// Enregistrements programmés, app fermée ou Shield en veille : un seul réveil est posé, pour le prochain enregistrement.
// Il réveille le processeur sans allumer l'écran (la TV et l'ampli restent éteints) et lance RecService.
object RecAlarm {
    const val ACTION = "com.example.iptvtv.REC_DUE"
    // Un peu d'avance : le temps que le réseau et la clé USB se réveillent.
    private const val LEAD = 30_000L
    private var set = -1L       // heure du réveil posé (0 = aucun, -1 = inconnu)

    // Appelé à chaque changement de la liste ; ne touche au réveil que si l'heure change.
    @Synchronized
    fun plan(c: Context, recs: List<Rec>, force: Boolean = false) {
        RemCard.plan(c, recs)
        try {
            val now = System.currentTimeMillis()
            val todo = recs.filter { it.kind == "rec" && it.state == "scheduled" }
            var at = 0L
            if (todo.isNotEmpty()) {
                val cfg = loadCfg(c)
                val l = todo.filter { it.stop + cfg.recStop * 60000L > now }.map { it.start - cfg.recStart * 60000L - LEAD }
                // Déjà l'heure : le service s'en occupe s'il tourne ; sinon, on le réveille tout de suite.
                val next = l.filter { it > now }.minOrNull() ?: 0L
                at = if (l.any { it <= now } && !RecService.running()) now + 5000L else next
            }
            if (!force && (at == set || (at in 1L..now + 6000L && set in now..now + 6000L))) return
            val app = c.applicationContext
            val am = app.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            val pi = PendingIntent.getBroadcast(app, 0, Intent(app, RecWake::class.java).setAction(ACTION), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            if (at == 0L) am.cancel(pi)
            else try {
                // La seule sorte de réveil qu'Android respecte à la minute près en veille profonde.
                val show = PendingIntent.getActivity(app, 1, Intent(app, MainActivity::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
                am.setAlarmClock(AlarmManager.AlarmClockInfo(at, show), pi)
            } catch (e: SecurityException) { am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi) }
            set = at
        } catch (e: Exception) { }
    }
    fun plan(c: Context) = plan(c, loadRecs(c), true)
}

// Réveil d'un enregistrement ; et, après un redémarrage de la Shield ou une mise à jour de l'app, réveils reposés.
class RecWake : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent?) {
        val a = i?.action ?: return
        if (a == RemCard.ACTION) { RemCard.due(c); return }
        val l = loadRecs(c)
        if (a == RecAlarm.ACTION) {
            // La Shield ne se rendort pas avant que le service ait pris le relais.
            try {
                (c.getSystemService(Context.POWER_SERVICE) as PowerManager)
                    .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "EliteTV:wake").acquire(60_000L)
            } catch (e: Exception) { }
            RecService.on(c)
        } else if (a == Intent.ACTION_BOOT_COMPLETED || a == Intent.ACTION_MY_PACKAGE_REPLACED) {
            // Coupure de courant pendant un enregistrement : il reprend.
            if (l.any { it.state == "recording" }) RecService.on(c)
            RecAlarm.plan(c, l, true)
            // « Start with the TV » : le service attend de nouveau les réveils ; après un redémarrage, l'app s'ouvre.
            WakeStart.service(c)
            if (a == Intent.ACTION_BOOT_COMPLETED) WakeStart.open(c)
        }
    }
}

// Enregistrements manqués ou incomplets, à dire une fois à la prochaine ouverture de l'app.
object RecNews {
    private fun sp(c: Context) = c.getSharedPreferences("recnews", 0)
    @Synchronized
    fun add(c: Context, id: String) { sp(c).edit().putStringSet("s", (sp(c).getStringSet("s", emptySet()) ?: emptySet()) + id).commit() }
    @Synchronized
    fun take(c: Context): List<Rec> {
        val s = sp(c).getStringSet("s", emptySet()) ?: emptySet()
        if (s.isEmpty()) return emptyList()
        sp(c).edit().remove("s").commit()
        return loadRecs(c).filter { it.id in s && it.note.isNotBlank() }.sortedByDescending { it.start }
    }
}
