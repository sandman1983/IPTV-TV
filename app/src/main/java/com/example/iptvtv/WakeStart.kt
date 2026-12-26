package com.example.iptvtv

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.delay

// « Start with the TV » : l'app s'ouvre quand l'appareil sort de veille ou redémarre.
// Android ne prévient d'un réveil qu'une app déjà en marche : un petit service attend, sans rien faire d'autre.
// Et il ne laisse une app s'ouvrir seule qu'avec l'autorisation « Display over other apps ».
object WakeStart {
    private const val EXTRA = "with_tv"
    var on by mutableStateOf(false); private set
    var allowed by mutableStateOf(true); private set
    var go by mutableStateOf(false)            // ouverte par le réveil : la dernière chaîne, si c'est le réglage

    fun load(c: Context) { on = PlayerPrefs.bool(c, "wake", false); look(c) }
    fun look(c: Context) { allowed = (Build.VERSION.SDK_INT < 29 && !MiniTv.on) || Settings.canDrawOverlays(c) }
    fun set(c: Context, v: Boolean) {
        PlayerPrefs.sp(c).edit().putBoolean("wake", v).apply()
        on = v; look(c)
        if (v) { service(c); if (!allowed) allow(c) } else c.stopService(Intent(c, WakeService::class.java))
    }
    fun service(c: Context) {
        if (!PlayerPrefs.bool(c, "wake", false)) return
        val i = Intent(c, WakeService::class.java)
        try { if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i) else c.startService(i) } catch (e: Exception) { }
    }
    // Page de l'autorisation dans les réglages de l'appareil (pour cette app, sinon la liste).
    fun allow(c: Context) {
        Lock.away = true
        for (i in listOf(
            Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + c.packageName)),
            Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION),
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + c.packageName))
        )) try { c.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); return } catch (e: Exception) { }
        Lock.away = false
    }
    fun open(c: Context) {
        if (!PlayerPrefs.bool(c, "wake", false) || RecService.seen) return
        try { c.startActivity(Intent(c, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra(EXTRA, true)) } catch (e: Exception) { }
    }
    // App déjà en mémoire (pas d'écran de démarrage) : voir MainActivity.
    fun take(i: Intent?) {
        if (i?.getBooleanExtra(EXTRA, false) != true) return
        i.removeExtra(EXTRA)
        go = SplashState.done
    }
}

class WakeService : Service() {
    private val main = Handler(Looper.getMainLooper())
    private val screen = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent?) {
            main.removeCallbacksAndMessages(null)
            // L'accueil de l'appareil s'affiche d'abord ; l'app passe devant juste après.
            if (i?.action == Intent.ACTION_SCREEN_ON) main.postDelayed({ WakeStart.open(applicationContext) }, 800L)
        }
    }
    override fun onBind(i: Intent?): IBinder? = null
    override fun onCreate() {
        super.onCreate()
        registerReceiver(screen, IntentFilter(Intent.ACTION_SCREEN_ON).apply { addAction(Intent.ACTION_SCREEN_OFF) })
    }
    override fun onStartCommand(i: Intent?, flags: Int, id: Int): Int {
        try { startForeground(72, note()) } catch (e: Exception) { }
        if (!PlayerPrefs.bool(this, "wake", false)) { stopSelf(); return START_NOT_STICKY }
        return START_STICKY
    }
    override fun onDestroy() {
        main.removeCallbacksAndMessages(null)
        try { unregisterReceiver(screen) } catch (e: Exception) { }
        super.onDestroy()
    }
    private fun note(): Notification {
        Lang.load(this)
        if (Build.VERSION.SDK_INT >= 26) (getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager)
            .createNotificationChannel(NotificationChannel("wake", tr("Start with the TV"), NotificationManager.IMPORTANCE_MIN))
        @Suppress("DEPRECATION")
        val b = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, "wake") else Notification.Builder(this).setPriority(Notification.PRIORITY_MIN)
        return b.setSmallIcon(android.R.drawable.ic_lock_power_off).setContentTitle("Elite TV").setContentText(tr("Start with the TV"))
            .setContentIntent(PendingIntent.getActivity(this, 1, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
            .setOngoing(true).build()
    }
}

// Settings > Player : l'interrupteur, et une seconde ligne seulement tant que l'autorisation manque.
fun LazyListScope.wakeItems() {
    item {
        val ctx = LocalContext.current
        LaunchedEffect(WakeStart.on, MiniTv.on, WakeStart.allowed) { while ((WakeStart.on || MiniTv.on) && !WakeStart.allowed) { delay(700); WakeStart.look(ctx) } }
        PSwitch("Start with the TV", "Opens when the device wakes up", WakeStart.on, { WakeStart.set(ctx, !WakeStart.on) })
    }
    item {
        val ctx = LocalContext.current
        PSwitch("Mini TV with the Home button", "The channel stays in a corner, without sound", MiniTv.on, { MiniTv.set(ctx, !MiniTv.on) })
    }
    if ((WakeStart.on || MiniTv.on) && !WakeStart.allowed) item {
        val ctx = LocalContext.current
        PItem("Permission needed", "Allow Elite TV in: Display over other apps", { WakeStart.allow(ctx) })
    }
}
