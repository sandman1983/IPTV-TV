@file:OptIn(androidx.media3.common.util.UnstableApi::class)

package com.example.iptvtv

import android.content.Context
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.ResolvingDataSource
import java.net.URLDecoder
import java.net.URLEncoder

// En-têtes HTTP propres à une chaîne (#EXTVLCOPT / #EXTHTTP) : on les garde dans l'adresse sous la forme
//   adresse|User-Agent=...&Referer=...
// puis le lecteur les retire de l'adresse et les ajoute à chaque requête (liste et segments).
class HdrHolder {
    @Volatile var cur: Map<String, String> = emptyMap()
    // Octets reçus du réseau (pour mesurer le débit réel du flux).
    @Volatile var bytes = 0L
}

// Le lecteur principal (pour l'info de débit dans la barre de zapping et le mini lecteur).
object StreamStats { @Volatile var main: HdrHolder? = null }

object StreamHdr {
    private val HDR = Regex("^[A-Za-z][A-Za-z0-9-]*=")

    fun join(url: String, h: Map<String, String>): String =
        if (h.isEmpty()) url
        else url + "|" + h.entries.joinToString("&") { URLEncoder.encode(it.key, "UTF-8") + "=" + URLEncoder.encode(it.value, "UTF-8") }

    private fun dec(s: String): String = try { URLDecoder.decode(s, "UTF-8") } catch (e: Exception) { s }

    fun split(u: String): Pair<String, Map<String, String>> {
        val i = u.indexOf('|')
        if (i <= 0) return Pair(u, emptyMap())
        val rest = u.substring(i + 1)
        if (!HDR.containsMatchIn(rest)) return Pair(u, emptyMap())
        val m = LinkedHashMap<String, String>()
        for (part in rest.split('&')) {
            val e = part.indexOf('=')
            if (e > 0) m[dec(part.substring(0, e))] = dec(part.substring(e + 1))
        }
        return Pair(u.substring(0, i), m)
    }

    // Fabrique de sources de données : agent VLC par défaut, remplacé par les en-têtes de la chaîne en cours.
    fun factory(ctx: Context, holder: HdrHolder): DataSource.Factory {
        val http = DefaultHttpDataSource.Factory()
            .setAllowCrossProtocolRedirects(true)
            .setDefaultRequestProperties(mapOf("User-Agent" to "VLC/3.0.18 LibVLC/3.0.18"))
            .setConnectTimeoutMs(15000)
            .setReadTimeoutMs(15000)
            // Compte les octets reçus : sert à afficher le débit mesuré (les flux IPTV l'annoncent rarement).
            .setTransferListener(object : androidx.media3.datasource.TransferListener {
                override fun onTransferInitializing(source: DataSource, dataSpec: androidx.media3.datasource.DataSpec, isNetwork: Boolean) {}
                override fun onTransferStart(source: DataSource, dataSpec: androidx.media3.datasource.DataSpec, isNetwork: Boolean) {}
                override fun onBytesTransferred(source: DataSource, dataSpec: androidx.media3.datasource.DataSpec, isNetwork: Boolean, bytesTransferred: Int) {
                    if (isNetwork) holder.bytes += bytesTransferred
                }
                override fun onTransferEnd(source: DataSource, dataSpec: androidx.media3.datasource.DataSpec, isNetwork: Boolean) {}
            })
        return ResolvingDataSource.Factory(DefaultDataSource.Factory(ctx, http)) { spec ->
            val h = holder.cur
            if (h.isEmpty()) spec else spec.withAdditionalHeaders(h)
        }
    }
}

// Images par seconde mesurées sur la vidéo : les chaînes en direct ne les annoncent presque jamais.
// On prend l'écart le plus courant entre deux images (heures du flux), donc une image perdue ne change rien.
class FpsMeter : androidx.media3.exoplayer.video.VideoFrameMetadataListener {
    @Volatile var fps = 0
        private set
    private val gaps = LongArray(40)
    private var n = 0
    private var last = Long.MIN_VALUE

    @Synchronized fun reset() { fps = 0; n = 0; last = Long.MIN_VALUE }

    @Synchronized override fun onVideoFrameAboutToBeRendered(
        presentationTimeUs: Long, releaseTimeNs: Long, format: androidx.media3.common.Format, mediaFormat: android.media.MediaFormat?
    ) {
        val d = presentationTimeUs - last
        val first = last == Long.MIN_VALUE
        last = presentationTimeUs
        if (first) return
        // Saut dans le flux (autre chaîne, coupure) : la mesure recommence.
        if (d <= 0L || d > 500_000L) { n = 0; return }
        gaps[n++] = d
        if (n < gaps.size) return
        n = 0
        val s = gaps.copyOf(); s.sort()
        val f = 1_000_000f / s[s.size / 2]
        // Valeurs de la télévision (23,98 -> 24, 29,97 -> 30, 59,94 -> 60) ; sinon la mesure arrondie.
        val std = intArrayOf(24, 25, 30, 50, 60).minByOrNull { kotlin.math.abs(it - f) } ?: 0
        fps = if (kotlin.math.abs(std - f) < std * 0.06f) std else Math.round(f)
    }
}

// Badge du son de la piste écoutée : « STEREO », « 5.1 », « DOLBY D 5.1 », « DOLBY D+ »… ; « ×2 » = deux pistes au choix.
fun audioBadge(t: androidx.media3.common.Tracks): String {
    val gs = t.groups.filter { it.type == androidx.media3.common.C.TRACK_TYPE_AUDIO }
    val g = gs.firstOrNull { it.isSelected } ?: gs.firstOrNull() ?: return ""
    val i = (0 until g.length).firstOrNull { g.isTrackSelected(it) } ?: 0
    val f = g.getTrackFormat(i)
    val m = f.sampleMimeType.orEmpty()
    val dolby = when {
        m == "audio/eac3-joc" -> "ATMOS"
        m == "audio/eac3" -> "DOLBY D+"
        m == "audio/ac3" -> "DOLBY D"
        m == "audio/ac4" -> "DOLBY AC-4"
        m.startsWith("audio/vnd.dts") -> "DTS"
        else -> ""
    }
    val ch = when {
        f.channelCount == 1 -> "MONO"
        f.channelCount == 2 -> if (dolby.isEmpty()) "STEREO" else "2.0"
        f.channelCount == 6 -> "5.1"
        f.channelCount == 8 -> "7.1"
        else -> ""
    }
    val txt = listOf(dolby, if (dolby == "ATMOS") "" else ch).filter { it.isNotEmpty() }.joinToString(" ")
    return if (gs.size > 1) (txt.ifEmpty { "AUDIO" } + " \u00d7" + gs.size) else txt
}
