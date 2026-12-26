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
import android.graphics.Color
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.SurfaceView
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.annotation.OptIn
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory

// Mini TV : Home pendant une chaîne en plein écran, et l'image continue dans le coin en bas à droite, par-dessus les autres apps.
// Android 11 n'a pas de mode « image dans l'image » pour les TV : l'app dessine sa propre petite fenêtre (même autorisation que
// « Start with the TV »). Sans son, sans jamais prendre la télécommande. Le lecteur principal est fermé avant (une seule connexion).
object MiniTv {
    var on by mutableStateOf(false); private set
    // Chaîne en plein écran en ce moment (null = autre écran, ou chaîne verrouillée).
    @Volatile var now: String? = null
    // L'app vient d'ouvrir elle-même un autre écran : ce n'est pas la touche Home.
    @Volatile var skipAt = 0L
    @Volatile var live: MiniTvService? = null
    // Retour dans l'app depuis la petite fenêtre : Home dans les 10 secondes = on n'en veut plus. (Certains écrans d'accueil,
    // comme Projectivy, gardent la touche Home pour eux : le deuxième appui n'arrive jamais jusqu'ici.)
    @Volatile private var backAt = 0L
    @Volatile var url = ""

    fun load(c: Context) { on = PlayerPrefs.bool(c, "minitv", false) }
    fun canDraw(c: Context) = Settings.canDrawOverlays(c)
    fun set(c: Context, v: Boolean) {
        PlayerPrefs.sp(c).edit().putBoolean("minitv", v).apply()
        on = v; WakeStart.look(c)
        if (v && !canDraw(c)) WakeStart.allow(c)
    }
    // Home (ou une touche d'app) : appelé par Android juste avant que l'app quitte l'écran.
    fun leave(c: Context) {
        val u = now ?: return
        if (System.currentTimeMillis() - backAt < 10_000L) { backAt = 0L; return }
        if (!on || Lock.away || !canDraw(c) || System.currentTimeMillis() - skipAt < 1500L || OneLine.blocks(u) != null) return
        url = u
        val i = Intent(c, MiniTvService::class.java)
        try { if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i) else c.startService(i) } catch (e: Exception) { }
    }
    // Rend true si la petite fenêtre jouait : le lecteur principal attend un instant que sa connexion soit fermée.
    fun stop(c: Context): Boolean {
        val s = live ?: return false
        s.close()
        backAt = System.currentTimeMillis()
        return true
    }
}

@OptIn(UnstableApi::class)
class MiniTvService : Service() {
    private val main = Handler(Looper.getMainLooper())
    private var box: View? = null
    private var exo: ExoPlayer? = null
    private var tries = 0
    private var born = 0L
    private val ears = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent?) {
            when (i?.action) {
                Intent.ACTION_SCREEN_OFF -> close()
                // Deuxième appui sur Home : la petite fenêtre se ferme.
                CLOSE -> if (i.getStringExtra("reason") == "homekey" && System.currentTimeMillis() - born > 1500L) close()
            }
        }
    }
    override fun onBind(i: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        MiniTv.live = this
        val f = IntentFilter(Intent.ACTION_SCREEN_OFF).apply { addAction(CLOSE) }
        // Messages du système seulement.
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(ears, f, Context.RECEIVER_EXPORTED) else registerReceiver(ears, f)
    }

    override fun onStartCommand(i: Intent?, flags: Int, id: Int): Int {
        try { startForeground(73, note()) } catch (e: Exception) { }
        if (i?.action == "close" || MiniTv.url.isEmpty()) { close(); return START_NOT_STICKY }
        if (exo == null) { born = System.currentTimeMillis(); whenFree(0) }
        return START_NOT_STICKY
    }

    // Le lecteur principal ferme sa connexion quand l'app a quitté l'écran ; la petite fenêtre s'ouvre ensuite.
    private fun whenFree(n: Int) {
        if (MiniTv.live !== this) return
        if (RecService.seen) { if (n < 30) main.postDelayed({ whenFree(n + 1) }, 100L) else close() }
        else main.postDelayed({ if (MiniTv.live === this && !RecService.seen) show() }, 500L)
    }

    @Suppress("DEPRECATION")
    private fun show() {
        try {
            val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
            val m = android.util.DisplayMetrics().also { wm.defaultDisplay.getRealMetrics(it) }
            val w = (m.widthPixels * 0.27f).toInt() / 2 * 2
            val h = w * 9 / 16
            val edge = (m.density * 1.5f).toInt().coerceAtLeast(1)
            val sv = SurfaceView(this)
            val b = FrameLayout(this).apply {
                setBackgroundColor(Color.argb(150, 255, 255, 255))      // fin liseré clair, comme les cartes
                setPadding(edge, edge, edge, edge)
                addView(sv, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
            }
            val p = WindowManager.LayoutParams(
                w + 2 * edge, h + 2 * edge,
                if (Build.VERSION.SDK_INT >= 26) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY else WindowManager.LayoutParams.TYPE_PHONE,
                // Ni sélection ni touches : la télécommande reste à l'app en dessous.
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
                PixelFormat.TRANSLUCENT
            ).apply { gravity = Gravity.BOTTOM or Gravity.END; x = (m.widthPixels * 0.025f).toInt(); y = (m.heightPixels * 0.04f).toInt() }
            wm.addView(b, p)
            box = b
            val (u, hd) = StreamHdr.split(MiniTv.url)
            val extractors = androidx.media3.extractor.DefaultExtractorsFactory().setTsExtractorFlags(
                androidx.media3.extractor.ts.DefaultTsPayloadReaderFactory.FLAG_ALLOW_NON_IDR_KEYFRAMES or
                    androidx.media3.extractor.ts.DefaultTsPayloadReaderFactory.FLAG_DETECT_ACCESS_UNITS)
            val x = ExoPlayer.Builder(this).setMediaSourceFactory(
                OneLine.gate(DefaultMediaSourceFactory(StreamHdr.factory(this, HdrHolder().also { it.cur = hd }), extractors))).build()
            exo = x
            // Pas de piste audio du tout : rien à mélanger avec l'autre app, et la sortie son lui reste entièrement.
            x.trackSelectionParameters = x.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, true).build()
            x.setVideoSurfaceView(sv)
            // Un enregistrement commence et prend la connexion : la petite fenêtre lui laisse la place.
            OneLine.join(x) { main.post { close() } }
            x.addListener(object : Player.Listener {
                override fun onPlayerError(e: PlaybackException) { again() }
                override fun onPlaybackStateChanged(s: Int) { if (s == Player.STATE_READY) tries = 0 else if (s == Player.STATE_ENDED) again() }
            })
            x.setMediaItem(MediaItem.fromUri(u))
            x.prepare()
            x.playWhenReady = true
        } catch (e: Exception) { close() }
    }

    // Coupure, ou connexion précédente pas encore libérée chez le fournisseur : trois essais, puis la fenêtre s'en va.
    private fun again() {
        if (tries++ >= 3) { close(); return }
        main.postDelayed({ exo?.let { it.seekToDefaultPosition(); it.prepare() } }, 2000L)
    }

    fun close() {
        main.removeCallbacksAndMessages(null)
        if (MiniTv.live === this) MiniTv.live = null
        exo?.let { OneLine.leave(it); try { it.release() } catch (e: Exception) { } }
        exo = null
        box?.let { try { (getSystemService(Context.WINDOW_SERVICE) as WindowManager).removeViewImmediate(it) } catch (e: Exception) { } }
        box = null
        stopSelf()
    }
    override fun onDestroy() {
        close()
        try { unregisterReceiver(ears) } catch (e: Exception) { }
        super.onDestroy()
    }

    private fun note(): Notification {
        Lang.load(this)
        if (Build.VERSION.SDK_INT >= 26) (getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager)
            .createNotificationChannel(NotificationChannel("minitv", "Mini TV", NotificationManager.IMPORTANCE_LOW))
        @Suppress("DEPRECATION")
        val b = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, "minitv") else Notification.Builder(this)
        // OK sur la notification : la petite fenêtre se ferme.
        val shut = PendingIntent.getService(this, 2, Intent(this, MiniTvService::class.java).setAction("close"), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        return b.setSmallIcon(android.R.drawable.ic_menu_slideshow).setContentTitle("Mini TV").setContentText(tr("OK closes it")).setContentIntent(shut).setOngoing(true).build()
    }
    private companion object { const val CLOSE = "android.intent.action.CLOSE_SYSTEM_DIALOGS" }
}
