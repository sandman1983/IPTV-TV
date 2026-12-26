package com.example.iptvtv

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.widget.TextView
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

// Minuterie de sommeil : au bout du temps choisi, le son baisse doucement, puis tout s'arrête sur un écran noir.
// La Shield s'endort ensuite toute seule (son propre réglage de veille), et éteint la TV avec elle.
object SleepTimer {
    val MINUTES = listOf(15, 30, 45, 60, 90)
    const val OFF = 0
    const val END = -1        // fin du programme (heure du guide)
    const val VIDEO = -2      // fin du film / de l'épisode en cours

    var choice by mutableStateOf(OFF); private set
    var at by mutableStateOf(0L); private set          // heure de l'arrêt (0 = aucune)
    // Dernière minute : secondes restantes (0 = pas affiché).
    var warn by mutableStateOf(0)
    const val MORE = 30
    @Volatile var fired = false

    fun set(c: Int, end: Long = 0L) {
        choice = c; warn = 0
        at = when { c > 0 -> System.currentTimeMillis() + c * 60000L; c == END -> end; else -> 0L }
        if (at == 0L && c != VIDEO) choice = OFF
    }
    // Une touche pendant la dernière minute : encore une demi-heure.
    fun more() { set(MORE) }
    // Le film ou l'épisode est fini : vrai = on s'arrête là (pas d'épisode suivant).
    fun videoEnd(c: Context): Boolean {
        if (choice != VIDEO) return false
        stop(c)
        return true
    }
    fun leaveVideo() { if (choice == VIDEO) set(OFF) }

    // Écran noir par-dessus l'app : elle passe en arrière-plan, donc tout s'arrête comme avec le bouton Home
    // (connexion fermée, film en pause à sa place) ; un enregistrement en cours continue.
    fun stop(c: Context) {
        fired = at > 0L && RecService.seen
        set(OFF)
        if (!RecService.seen) return
        MiniTv.skipAt = System.currentTimeMillis()
        try { c.startActivity(Intent(c, SleepActivity::class.java)) } catch (e: Exception) { }
    }
}

class SleepActivity : Activity() {
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val t = TextView(this)
        t.setBackgroundColor(Color.BLACK)
        t.setTextColor(Color.rgb(0x6A, 0x6A, 0x6A))
        t.textSize = 14f
        t.gravity = Gravity.CENTER
        t.text = tr("Good night. Press any key to continue.")
        setContentView(t)
        @Suppress("DEPRECATION")
        t.systemUiVisibility = View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
        // Puis noir complet.
        t.postDelayed({ t.text = "" }, 8000)
    }
    // Rallumée après la veille : l'app revient directement, sans touche de plus.
    override fun onRestart() { super.onRestart(); finish() }
    // Au relâché : la touche ne fait rien d'autre dans l'app.
    private var down = false
    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        if (e.keyCode in listOf(KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.KEYCODE_VOLUME_DOWN, KeyEvent.KEYCODE_VOLUME_MUTE)) return super.dispatchKeyEvent(e)
        if (e.action == KeyEvent.ACTION_DOWN) down = true
        else if (e.action == KeyEvent.ACTION_UP && down) finish()
        return true
    }
}
