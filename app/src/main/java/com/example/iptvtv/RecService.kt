package com.example.iptvtv

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.drawable.Icon
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// Enregistrement qui continue quand on quitte l'app (bouton Home, autre app, Exit) : tant qu'un enregistrement tourne,
// ce service dit à Android de garder Elite TV en vie, avec la notification qu'il exige.
// C'est aussi lui que le réveil (RecAlarm) lance pour un enregistrement programmé, app fermée ou Shield en veille.
// L'enregistrement lui-même reste dans Dvr : si ce service ne peut pas démarrer, il se fait comme avant.
class RecService : Service() {
    private var lastId = 0
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    @Volatile private var loop: Job? = null
    private var cpu: PowerManager.WakeLock? = null
    private var wifi: WifiManager.WifiLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        lastId = startId
        live = this
        // Toujours en premier, même si l'enregistrement est déjà fini : Android ferme l'app sinon.
        try {
            if (Build.VERSION.SDK_INT >= 29) startForeground(NOTE, note(), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
            else startForeground(NOTE, note())
        } catch (e: Exception) { }
        awake()
        look()
        // Fermé par le système en plein enregistrement : Android relance le service, et l'enregistrement reprend.
        return START_STICKY
    }

    // Toutes les 10 s : lance ce qui est l'heure, tant qu'il reste quelque chose à faire. L'écran n'est jamais allumé. (fil principal)
    private fun look() {
        if (loop?.isActive == true) return
        loop = scope.launch {
            while (true) {
                try { Dvr.turn(applicationContext) } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e }
                if (!Dvr.active() && !Dvr.pending(applicationContext)) break
                sync()
                delay(10_000)
            }
            loop = null
            sync()
        }
    }

    // Un enregistrement a commencé ou fini : texte à jour, ou arrêt s'il n'y en a plus. (fil principal)
    private fun refresh() {
        if (Dvr.active() || Dvr.pending(this)) {
            if (loop?.isActive != true) look()
            try { (getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).notify(NOTE, note()) } catch (e: Exception) { }
        } else {
            asleep()
            // Le réveil du prochain enregistrement est posé avant de se rendormir.
            RecAlarm.plan(this)
            // Avec le numéro du dernier départ : un nouvel enregistrement demandé à l'instant n'est pas arrêté.
            stopSelfResult(lastId)
        }
    }

    // La Shield en veille : le processeur et le Wi-Fi restent disponibles le temps de l'enregistrement.
    @Suppress("DEPRECATION")
    private fun awake() {
        try {
            if (cpu == null) cpu = (getSystemService(Context.POWER_SERVICE) as PowerManager)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "EliteTV:rec").also { it.setReferenceCounted(false) }
            cpu?.acquire(12 * 3600_000L)
        } catch (e: Exception) { }
        try {
            if (wifi == null) wifi = (applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager)
                .createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "EliteTV:rec").also { it.setReferenceCounted(false) }
            wifi?.acquire()
        } catch (e: Exception) { }
    }

    private fun asleep() {
        try { cpu?.let { if (it.isHeld) it.release() } } catch (e: Exception) { }
        try { wifi?.let { if (it.isHeld) it.release() } } catch (e: Exception) { }
    }

    override fun onDestroy() {
        scope.cancel()
        asleep()
        if (live === this) live = null
        super.onDestroy()
    }

    private fun note(): Notification {
        Lang.load(this)     // app fermée : le service peut tourner sans l'écran
        val on = try { Dvr.current(this) } catch (e: Exception) { emptyList() }
        if (Build.VERSION.SDK_INT >= 26) {
            // Discrète : ni son, ni bulle par-dessus l'image.
            (getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager)
                .createNotificationChannel(NotificationChannel(CHAN, tr("Recording"), NotificationManager.IMPORTANCE_LOW))
        }
        @Suppress("DEPRECATION")
        val b = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, CHAN) else Notification.Builder(this)
        val open = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return b.setSmallIcon(dot())
            .setContentTitle(if (on.size > 1) tr("${on.size} recordings in progress") else on.firstOrNull()?.let { tr("Recording") + " · " + it.title } ?: tr("Preparing a recording"))
            .setContentText(if (on.size > 1) on.joinToString(" · ") { it.title } else niceName(on.firstOrNull()?.chName.orEmpty()))
            .setContentIntent(PendingIntent.getActivity(this, 0, open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
            .setOngoing(true)
            .build()
    }

    // Icône : un point dans un anneau.
    private fun dot(): Icon {
        val s = 96
        val bmp = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.color = android.graphics.Color.WHITE
        c.drawCircle(s / 2f, s / 2f, 22f, p)
        p.style = Paint.Style.STROKE
        p.strokeWidth = 8f
        c.drawCircle(s / 2f, s / 2f, 38f, p)
        return Icon.createWithBitmap(bmp)
    }

    companion object {
        private const val NOTE = 71
        private const val CHAN = "rec"
        @Volatile private var live: RecService? = null
        fun running(): Boolean = live != null
        // Elite TV est à l'écran.
        @Volatile var seen = false

        // Un enregistrement commence.
        fun on(c: Context) {
            val app = c.applicationContext
            try {
                val i = Intent(app, RecService::class.java)
                if (Build.VERSION.SDK_INT >= 26) app.startForegroundService(i) else app.startService(i)
            } catch (e: Exception) { }
        }

        // Un enregistrement a changé d'état ou s'est terminé.
        fun sync() { Handler(Looper.getMainLooper()).post { live?.refresh() } }
    }
}
