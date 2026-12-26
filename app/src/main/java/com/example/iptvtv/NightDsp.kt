package com.example.iptvtv

import java.nio.ByteBuffer
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

// Son de nuit : les scènes fortes sont baissées, les passages faibles remontés, les voix un peu avancées et les basses
// adoucies. Travaille sur du PCM 16 bits, toutes les voies ensemble (l'image stéréo ne bouge pas).
class NightDsp(private val ch: Int, rate: Int) {
    private class Bq(val b0: Float, val b1: Float, val b2: Float, val a1: Float, val a2: Float)
    // Voix : +3,5 dB autour de 2,5 kHz. Basses : -5 dB sous 120 Hz.
    private val voice = peak(rate, 2500.0, 0.8, 3.5)
    private val bass = lowShelf(rate, 120.0, -5.0)
    private val z = FloatArray(ch * 4)
    // 5.1 / 7.1 : la voie centrale porte les voix, la voie 4 les grosses basses.
    private val vol = FloatArray(ch) { c -> if (ch >= 6 && c == 2) db(3.0) else if (ch >= 6 && c == 3) db(-6.0) else if (ch >= 6) db(-1.5) else 1f }
    private val x = FloatArray(ch)
    private val step = 16
    private val up = coef(rate, 0.008); private val down = coef(rate, 0.30)       // montée 8 ms, descente 300 ms
    private val lim = exp(-1.0 / (0.12 * rate)).toFloat()                        // le limiteur relâche en 120 ms
    private val fade = 1f / (0.06f * rate)                                        // marche / arrêt sans claquement
    private var env = 0f; private var gain = 1f; private var target = 1f; private var inc = 0f
    private var pk = 1f; private var mix = 0f; private var n = 0; private var sum = 0f

    private fun db(v: Double) = 10.0.pow(v / 20).toFloat()
    private fun coef(rate: Int, s: Double) = exp(-step / (s * rate)).toFloat()
    private fun peak(r: Int, f: Double, q: Double, g: Double): Bq {
        val a = 10.0.pow(g / 40); val w = 2 * PI * f / r; val al = sin(w) / (2 * q); val a0 = 1 + al / a
        return Bq(((1 + al * a) / a0).toFloat(), (-2 * cos(w) / a0).toFloat(), ((1 - al * a) / a0).toFloat(), (-2 * cos(w) / a0).toFloat(), ((1 - al / a) / a0).toFloat())
    }
    private fun lowShelf(r: Int, f: Double, g: Double): Bq {
        val a = 10.0.pow(g / 40); val w = 2 * PI * f / r; val c = cos(w); val s = sin(w) / 2 * sqrt(2.0) * 2 * sqrt(a) / 1.0
        val k = s; val a0 = (a + 1) + (a - 1) * c + k
        return Bq((a * ((a + 1) - (a - 1) * c + k) / a0).toFloat(), (2 * a * ((a - 1) - (a + 1) * c) / a0).toFloat(), (a * ((a + 1) - (a - 1) * c - k) / a0).toFloat(),
            (-2 * ((a - 1) + (a + 1) * c) / a0).toFloat(), (((a + 1) + (a - 1) * c - k) / a0).toFloat())
    }

    // Niveau d'entrée (dB) -> gain (dB) : +8 dB pour les chuchotements, à peu près rien pour une voix normale, jusqu'à -12 dB pour les
    // explosions. Sous -58 dB (souffle, silence), rien n'est remonté.
    private fun curve(l: Float): Float {
        val over = l + 34f
        val g = if (over > 0) 8f - over * 0.72f else 8f
        return if (l < -58f) g * ((l + 72f) / 14f).coerceIn(0f, 1f) else g
    }

    fun flush() { z.fill(0f); env = 0f; gain = 1f; target = 1f; inc = 0f; pk = 1f; n = 0; sum = 0f }

    // on = false : le son d'origine passe tel quel (à l'octet près une fois le fondu terminé).
    fun run(i: ByteBuffer, o: ByteBuffer, on: Boolean) {
        if (!on && mix <= 0f) { o.put(i); return }
        while (i.remaining() >= ch * 2) {
            var p = 0f; var e = 0f
            mix = if (on) (mix + fade).coerceAtMost(1f) else (mix - fade).coerceAtLeast(0f)
            val at = i.position()
            for (c in 0 until ch) {
                var v = i.short / 32768f
                val k = c * 4
                val y = voice.b0 * v + z[k]; z[k] = voice.b1 * v - voice.a1 * y + z[k + 1]; z[k + 1] = voice.b2 * v - voice.a2 * y; v = y
                val y2 = bass.b0 * v + z[k + 2]; z[k + 2] = bass.b1 * v - bass.a1 * y2 + z[k + 3]; z[k + 3] = bass.b2 * v - bass.a2 * y2; v = y2 * vol[c]
                x[c] = v; e += v * v; val a = abs(v); if (a > p) p = a
            }
            sum += if (ch >= 6) e else e / ch
            if (++n == step) {
                val m = sum / step; n = 0; sum = 0f
                val k = if (m > env) up else down
                env = m + (env - m) * k + 1e-12f
                target = 10f.pow(curve(10f * log10(env)) / 20f)
                inc = (target - gain) / step
            }
            gain += inc
            // Limiteur : jamais de saturation, même au tout début d'une explosion.
            val want = if (p * gain > 0.89f) 0.89f / (p * gain) else 1f
            pk = if (want < pk) want else 1f + (pk - 1f) * lim
            if (pk > want) pk = want
            val g = gain * pk
            for (c in 0 until ch) {
                val dry = i.getShort(at + c * 2) / 32768f
                val v = dry + (x[c] * g - dry) * mix
                o.putShort((v * 32768f).toInt().coerceIn(-32768, 32767).toShort())
            }
        }
        if (mix <= 0f) flush()
    }
}
