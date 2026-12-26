package com.example.iptvtv

import android.content.Context
import androidx.annotation.OptIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import java.nio.ByteOrder

// Son de nuit : un seul réglage pour toutes les chaînes et tous les films (NightDsp fait le travail).
object Night {
    var on by mutableStateOf(false); private set
    @Volatile var live = false            // lu par le fil du son
    @Volatile var ran = 0L                // dernier passage du son par ici (jamais en passthrough : l'ampli décode)
    fun load(c: Context) { on = PlayerPrefs.bool(c, "night", false); live = on }
    fun flip(c: Context) { on = !on; live = on; PlayerPrefs.sp(c).edit().putBoolean("night", on).apply() }
}

// Toujours dans la chaîne du son (allumer / éteindre n'interrompt rien) ; éteint, le son passe tel quel.
@OptIn(UnstableApi::class)
class NightProcessor : BaseAudioProcessor() {
    private var dsp: NightDsp? = null
    override fun onConfigure(f: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat =
        if (f.encoding == C.ENCODING_PCM_16BIT && f.channelCount in 1..8) f else AudioProcessor.AudioFormat.NOT_SET
    override fun queueInput(i: ByteBuffer) {
        val n = i.remaining()
        if (n == 0) return
        val d = dsp ?: NightDsp(inputAudioFormat.channelCount, inputAudioFormat.sampleRate).also { dsp = it }
        i.order(ByteOrder.nativeOrder())
        val o = replaceOutputBuffer(n)
        d.run(i, o, Night.live)
        i.position(i.limit())
        o.flip()
        Night.ran = System.currentTimeMillis()
    }
    override fun onFlush() { dsp = null }
    override fun onReset() { dsp = null }
}

// La même ligne dans le panneau du lecteur et dans Settings > Player.
@Composable
fun NightSwitch(playing: Boolean = false, autoFocus: Boolean = false) {
    val ctx = LocalContext.current
    // Vidéo en cours, mais son envoyé tel quel à l'ampli : dit pourquoi rien ne change.
    val raw = remember { playing && ctx.getSharedPreferences("iptv_audio", Context.MODE_PRIVATE).getBoolean("pt", false) && System.currentTimeMillis() - Night.ran > 3000L }
    PSwitch("Night sound", if (raw) "Not here: the amplifier decodes this sound" else "Quieter loud scenes, clearer voices", Night.on, { Night.flip(ctx) }, autoFocus = autoFocus)
}
