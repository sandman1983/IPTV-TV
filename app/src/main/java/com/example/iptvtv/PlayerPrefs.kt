package com.example.iptvtv

import android.content.Context
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.mediacodec.MediaCodecUtil
import java.security.SecureRandom
import java.security.cert.X509Certificate
import javax.net.ssl.HostnameVerifier
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

// Réglages du lecteur (page Settings > Player). Stockés dans les préférences "iptv_player".
object PlayerPrefs {
    fun sp(c: Context) = c.getSharedPreferences("iptv_player", Context.MODE_PRIVATE)
    fun str(c: Context, k: String, d: String): String = sp(c).getString(k, d) ?: d
    fun bool(c: Context, k: String, d: Boolean): Boolean = sp(c).getBoolean(k, d)

    // Taille du tampon en secondes (5, 10, 20, 30, 60)
    fun bufferSec(c: Context): Int = (str(c, "buf", "20").toIntOrNull() ?: 20).coerceIn(5, 60)

    // Décodeurs "software" en premier si demandé (appliqué au démarrage de l'app).
    @OptIn(UnstableApi::class)
    // Lecteurs de l'app (direct, enregistrements, multiview) : même réglage passthrough / décodeurs partout.
    fun renderers(c: Context): DefaultRenderersFactory {
        val passthrough = c.getSharedPreferences("iptv_audio", Context.MODE_PRIVATE).getBoolean("pt", false)
        AudioSync.load(c)
        Night.load(c)
        val f = if (passthrough) {
            // Passthrough : sortie audio d'origine, avec le décalage audio (Audio delay) appliqué.
            object : DefaultRenderersFactory(c) {
                override fun buildAudioSink(
                    context: Context, enableFloatOutput: Boolean, enableAudioTrackPlaybackParams: Boolean
                ): androidx.media3.exoplayer.audio.AudioSink? =
                    // Comme la sortie d'origine de Media3, plus le son de nuit (sans effet sur le Dolby envoyé tel quel).
                    androidx.media3.exoplayer.audio.DefaultAudioSink.Builder(context)
                        .setEnableFloatOutput(enableFloatOutput)
                        .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                        .setAudioProcessors(arrayOf<androidx.media3.common.audio.AudioProcessor>(NightProcessor()))
                        .build()
                        .let { SyncSink(it) }
            }.setEnableDecoderFallback(true)
        } else {
            // Passthrough désactivé : le son est décodé en PCM stéréo par l'app (pas de Dolby envoyé à l'ampli).
            object : DefaultRenderersFactory(c) {
                override fun buildAudioSink(
                    context: Context, enableFloatOutput: Boolean, enableAudioTrackPlaybackParams: Boolean
                ): androidx.media3.exoplayer.audio.AudioSink? =
                    androidx.media3.exoplayer.audio.DefaultAudioSink.Builder(context)
                        .setAudioCapabilities(androidx.media3.exoplayer.audio.AudioCapabilities.DEFAULT_AUDIO_CAPABILITIES)
                        .setAudioProcessors(arrayOf<androidx.media3.common.audio.AudioProcessor>(NightProcessor()))
                        .setEnableFloatOutput(enableFloatOutput)
                        .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                        .build()
                        .let { SyncSink(it) }
            }.setEnableDecoderFallback(true)
        }
        applyCodecs(c, f)
        return f
    }

    fun applyCodecs(c: Context, f: DefaultRenderersFactory) {
        val vSoft = str(c, "vdec", "hw") == "sw"
        val aSoft = str(c, "adec", "hw") == "sw"
        if (!vSoft && !aSoft) return
        try {
            val sel = MediaCodecSelector { mime, secure, tunneling ->
                val l = MediaCodecUtil.getDecoderInfos(mime, secure, tunneling)
                val soft = (mime.startsWith("video/") && vSoft) || (mime.startsWith("audio/") && aSoft)
                if (soft) l.sortedByDescending { it.softwareOnly } else l
            }
            // Méthode officielle de Media3 (plus de réflexion : compatible R8 et futures versions).
            f.setMediaCodecSelector(sel)
        } catch (t: Throwable) {
            // si cette version du lecteur ne le permet pas, on garde le décodage matériel
        }
    }

    private var origFactory: SSLSocketFactory? = null
    private var origVerifier: HostnameVerifier? = null
    private var origSaved = false
    @Volatile var srcInsecure = false

    // "Allow insecure streams" : ne vérifie plus les certificats SSL (serveurs IPTV mal configurés).
    fun applyInsecure(on: Boolean) {
        try {
            if (!origSaved) {
                origFactory = HttpsURLConnection.getDefaultSSLSocketFactory()
                origVerifier = HttpsURLConnection.getDefaultHostnameVerifier()
                origSaved = true
            }
            if (on) {
                val tm = arrayOf<TrustManager>(object : X509TrustManager {
                    override fun checkClientTrusted(chain: Array<X509Certificate>?, authType: String?) {}
                    override fun checkServerTrusted(chain: Array<X509Certificate>?, authType: String?) {}
                    override fun getAcceptedIssuers(): Array<X509Certificate> = arrayOf()
                })
                val ctx = SSLContext.getInstance("TLS")
                ctx.init(null, tm, SecureRandom())
                HttpsURLConnection.setDefaultSSLSocketFactory(ctx.socketFactory)
                HttpsURLConnection.setDefaultHostnameVerifier { _, _ -> true }
            } else {
                origFactory?.let { HttpsURLConnection.setDefaultSSLSocketFactory(it) }
                origVerifier?.let { HttpsURLConnection.setDefaultHostnameVerifier(it) }
            }
        } catch (t: Throwable) { }
    }
}

// Applique tout ce qui peut l'être en direct (au démarrage et à chaque retour des réglages).
@OptIn(UnstableApi::class)
fun applyPlayerPrefs(ctx: Context, exo: ExoPlayer) {
    try {
        exo.setVideoChangeFrameRateStrategy(
            if (PlayerPrefs.bool(ctx, "afr", true)) C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_ONLY_IF_SEAMLESS
            else C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_OFF
        )
    } catch (t: Throwable) { }
    try {
        val tl = PlayerPrefs.str(ctx, "tlang", "")
        val al = PlayerPrefs.str(ctx, "alang", "")
        exo.trackSelectionParameters = exo.trackSelectionParameters.buildUpon()
            .setPreferredTextLanguage(if (tl.isEmpty()) null else tl)
            .setPreferredAudioLanguage(if (al.isEmpty()) null else al)
            .build()
    } catch (t: Throwable) { }
    PlayerPrefs.applyInsecure(PlayerPrefs.bool(ctx, "insecure", false) || PlayerPrefs.srcInsecure)
}

// Ligne de réglage qui change de valeur à chaque OK (comme les autres réglages de l'app).
@Composable
fun PrefCycle(
    title: String, key: String, options: List<Pair<String, String>>, def: String,
    note: String = "", autoFocus: Boolean = false
) {
    val ctx = LocalContext.current
    var v by remember { mutableStateOf(PlayerPrefs.str(ctx, key, def)) }
    val label = options.firstOrNull { it.first == v }?.second ?: v
    PItem(
        title, label + note,
        {
            val i = options.indexOfFirst { it.first == v }
            v = options[(i + 1) % options.size].first
            PlayerPrefs.sp(ctx).edit().putString(key, v).apply()
        },
        autoFocus = autoFocus
    )
}

@Composable
fun PrefSwitch(title: String, sub: String, key: String, def: Boolean) {
    val ctx = LocalContext.current
    var v by remember { mutableStateOf(PlayerPrefs.bool(ctx, key, def)) }
    PSwitch(title, sub, v, {
        v = !v
        PlayerPrefs.sp(ctx).edit().putBoolean(key, v).apply()
    })
}

// ---------------------------------------------------------------------------
// Style des sous-titres (comme Netflix / Plex) : taille et fond, gardés sur l'appareil.
// ---------------------------------------------------------------------------
object SubStyle {
    val SIZES = listOf("Small", "Medium", "Large")
    private val SCALE = listOf(0.8f, 1f, 1.3f)
    val BGS = listOf("Outline", "Shadow", "Dark box")
    // Position : 0 = en bas de l'écran (dans la bande noire des films larges, comme Netflix), 1 = sur l'image.
    val POS = listOf("In the black bar", "On the picture")
    var size by mutableStateOf(1)
    var bg by mutableStateOf(0)
    var pos by mutableStateOf(0)
    private var loaded = false
    fun load(c: Context) {
        if (loaded) return
        loaded = true
        val p = c.getSharedPreferences("sub_style", 0)
        // Plus de « Small » : seulement Medium (1) ou Large (2), réglés par un interrupteur.
        size = p.getInt("size", 1).coerceIn(1, SIZES.size - 1)
        bg = p.getInt("bg", 0).coerceIn(0, BGS.size - 1)
        pos = p.getInt("pos", 0).coerceIn(0, POS.size - 1)
    }
    fun save(c: Context) { c.getSharedPreferences("sub_style", 0).edit().putInt("size", size).putInt("bg", bg).putInt("pos", pos).apply() }
    fun nextBg(c: Context) { bg = (bg + 1) % BGS.size; save(c) }

    // Appliqué à la vue du lecteur (dans le "update" de l'AndroidView).
    @OptIn(UnstableApi::class)
    fun apply(pv: androidx.media3.ui.PlayerView) {
        load(pv.context)
        val sv = pv.subtitleView ?: return
        applyTo(sv)
    }

    // Même style pour une vue de sous-titres séparée (sous-titres « dans la bande noire »).
    @OptIn(UnstableApi::class)
    fun applyTo(sv: androidx.media3.ui.SubtitleView, k: Float = 1f) {
        load(sv.context)
        // Nos réglages passent avant ceux du fichier (taille, couleurs), sinon certains .ass restent minuscules.
        sv.setApplyEmbeddedFontSizes(false)
        sv.setApplyEmbeddedStyles(false)
        sv.setFractionalTextSize(androidx.media3.ui.SubtitleView.DEFAULT_TEXT_SIZE_FRACTION * SCALE[size.coerceIn(0, SCALE.size - 1)] * k)
        val white = android.graphics.Color.WHITE
        val black = android.graphics.Color.BLACK
        val style = when (bg) {
            1 -> androidx.media3.ui.CaptionStyleCompat(white, android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT,
                androidx.media3.ui.CaptionStyleCompat.EDGE_TYPE_DROP_SHADOW, black, null)
            2 -> androidx.media3.ui.CaptionStyleCompat(white, 0xC0000000.toInt(), android.graphics.Color.TRANSPARENT,
                androidx.media3.ui.CaptionStyleCompat.EDGE_TYPE_NONE, black, null)
            else -> androidx.media3.ui.CaptionStyleCompat(white, android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT,
                androidx.media3.ui.CaptionStyleCompat.EDGE_TYPE_OUTLINE, black, null)
        }
        sv.setStyle(style)
    }
}

// ---------------------------------------------------------------------------
// Pistes choisies, gardées par série (comme Netflix) : audio et sous-titres choisis sur un épisode
// sont repris aux épisodes suivants (même langue, même type : « Forced », « Full »…), ou « Off ».
// ---------------------------------------------------------------------------
object TrackMem {
    private const val SEP = "\u0001"
    private fun sp(c: Context) = c.getSharedPreferences("trk_mem", 0)
    private fun forced(f: androidx.media3.common.Format) = f.selectionFlags and C.SELECTION_FLAG_FORCED != 0

    // g == null : sous-titres désactivés.
    fun save(c: Context, key: String, type: Int, g: androidx.media3.common.Tracks.Group?) {
        if (key.isBlank()) return
        val v = if (g == null) "off" else {
            val f = g.getTrackFormat(0)
            listOf(f.language ?: "", f.label ?: "", if (forced(f)) "1" else "0").joinToString(SEP)
        }
        sp(c).edit().putString("$key|$type", v).apply()
    }

    @OptIn(UnstableApi::class)
    fun apply(c: Context, key: String, exo: ExoPlayer, t: androidx.media3.common.Tracks) {
        if (key.isBlank()) return
        val b = exo.trackSelectionParameters.buildUpon()
        var changed = false
        for (type in listOf(C.TRACK_TYPE_AUDIO, C.TRACK_TYPE_TEXT)) {
            val v = sp(c).getString("$key|$type", null) ?: continue
            if (v == "off") {
                if (type == C.TRACK_TYPE_TEXT) { b.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true); changed = true }
                continue
            }
            val p = v.split(SEP)
            val lang = p.getOrElse(0) { "" }; val label = p.getOrElse(1) { "" }; val fz = p.getOrElse(2) { "0" } == "1"
            val gs = t.groups.filter { it.type == type }
            fun f(g: androidx.media3.common.Tracks.Group) = g.getTrackFormat(0)
            val m = gs.firstOrNull { (f(it).language ?: "") == lang && (f(it).label ?: "") == label }
                ?: gs.firstOrNull { (f(it).language ?: "") == lang && forced(f(it)) == fz }
                ?: gs.firstOrNull { (f(it).language ?: "") == lang }
            if (m != null) {
                b.setTrackTypeDisabled(type, false).setOverrideForType(androidx.media3.common.TrackSelectionOverride(m.mediaTrackGroup, 0))
                changed = true
            }
        }
        if (changed) exo.trackSelectionParameters = b.build()
    }
}


// Décalage audio (Audio delay, dans Audio & subtitles) : + = le son arrive plus tard, - = plus tôt.
// Gardé PAR CHAÎNE (et par film / série dans le VOD) : chaque lecteur annonce ce qu'il lit avec use().
// L'horloge du lecteur suit le son : on décale la position annoncée, et l'image se cale dessus.
object AudioSync {
    @Volatile var offsetMs = 0
    @Volatile var key = ""
    private fun sp(c: Context) = c.getSharedPreferences("adelay", Context.MODE_PRIVATE)
    fun load(c: Context) { }
    // Lecture d'une chaîne / d'un titre : son décalage à lui (0 si jamais réglé). Rend la clé précédente.
    fun use(c: Context, k: String): String {
        val prev = key
        key = k
        offsetMs = if (k.isEmpty()) 0 else sp(c).getInt(k, 0)
        return prev
    }
    fun set(c: Context, ms: Int) {
        offsetMs = ms
        if (key.isEmpty()) return
        sp(c).edit().apply { if (ms == 0) remove(key) else putInt(key, ms) }.apply()
    }
    fun label(ms: Int): String = when {
        ms == 0 -> "Off"
        ms > 0 -> "+$ms ms (sound later)"
        else -> "$ms ms (sound earlier)"
    }
    val OPTIONS: List<Int> = (-20..20).map { it * 50 }   // -1000 ms … +1000 ms, pas de 50 ms
}

@OptIn(UnstableApi::class)
class SyncSink(sink: androidx.media3.exoplayer.audio.AudioSink) : androidx.media3.exoplayer.audio.ForwardingAudioSink(sink) {
    override fun getCurrentPositionUs(sourceEnded: Boolean): Long {
        val p = super.getCurrentPositionUs(sourceEnded)
        return if (p == androidx.media3.exoplayer.audio.AudioSink.CURRENT_POSITION_NOT_SET) p else p + AudioSync.offsetMs * 1000L
    }
}
