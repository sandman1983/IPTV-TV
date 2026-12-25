package com.example.iptvtv

import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.system.Os
import androidx.media3.common.C
import androidx.media3.common.util.TimestampAdjuster
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorInput
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.ExtractorsFactory
import androidx.media3.extractor.PositionHolder
import androidx.media3.extractor.SeekMap
import androidx.media3.extractor.SeekPoint
import androidx.media3.extractor.ts.DefaultTsPayloadReaderFactory
import androidx.media3.extractor.ts.TsExtractor

// Enregistrements (.ts) dont le lecteur ne sait pas trouver la durée : l'horloge de la chaîne y repart de zéro (coupure du flux,
// remise à l'heure), ou elle est trop espacée pour lui (chaînes 4K). Il refusait alors tout saut et revenait au début.
// On lit cette horloge à quelques endroits du fichier pour refaire la ligne de temps : durée, barre et sauts marchent.
// Les fichiers que le lecteur comprend déjà sont lus comme avant.

// Ligne de temps d'un fichier : à tel octet, tel moment (en microsecondes, depuis le début).
class TsMap(private val at: LongArray, private val time: LongArray, val breaks: LongArray, val ends: LongArray, val duration: Long, val plain: Boolean) {
    fun timeAt(pos: Long): Long {
        val i = at.indexOfLast { it <= pos }
        if (i < 0) return 0L
        if (i == at.size - 1) return time[i]
        val d = at[i + 1] - at[i]
        return if (d <= 0L) time[i] else time[i] + ((time[i + 1] - time[i]).toDouble() * (pos - at[i]) / d).toLong()
    }
    fun posAt(t: Long): Long {
        val i = time.indexOfLast { it <= t }
        if (i < 0) return 0L
        if (i == at.size - 1) return at[i]
        val d = time[i + 1] - time[i]
        val p = if (d <= 0L) at[i] else at[i] + ((at[i + 1] - at[i]).toDouble() * (t - time[i]) / d).toLong()
        // Début d'un paquet de 188 octets, compté depuis le début de sa connexion.
        val base = breaks.lastOrNull { it <= p } ?: 0L
        return base + (p - base) / 188L * 188L
    }
    // Prochain saut d'horloge : fin de l'ancienne connexion, puis début sûr de la suivante (les quelques paquets entre les deux,
    // dont on ne sait pas à quelle horloge ils sont, sont passés).
    fun next(pos: Long): Pair<Long, Long>? { val i = breaks.indexOfFirst { it > pos }; return if (i < 0) null else ends[i] to breaks[i] }
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
object RecTs {
    private const val WRAP = (1L shl 33) * 300L          // l'horloge (27 MHz) repart de zéro toutes les 26 h
    private const val SEC = 27_000_000L
    private const val NEAR = 600L * 188L                 // où le lecteur cherche l'horloge, au début et à la fin du fichier
    private val cache = java.util.concurrent.ConcurrentHashMap<String, TsMap>()

    // Premier octet et valeur d'une horloge à partir de « from » ; null = aucune dans « span » octets.
    private fun clock(read: (Long, ByteArray, Int) -> Int, from: Long, span: Int, limit: Long, last: Boolean = false): LongArray? {
        // Le plus souvent, l'horloge est tout près : on lit d'abord un petit morceau.
        if (!last && span > 130_000) { clock(read, from, 40_000, limit)?.let { return it }; clock(read, from, 130_000, limit)?.let { return it } }
        val want = minOf(span.toLong(), limit - from).toInt()
        if (want < 188 * 3) return null
        val b = ByteArray(want)
        var n = 0
        while (n < want) { val r = read(from + n, b, n); if (r <= 0) break; n += r }
        var i = 0
        while (i + 376 < n && !(b[i] == SYNC && b[i + 188] == SYNC && b[i + 376] == SYNC)) i++
        var hit: LongArray? = null
        while (i + 188 <= n) {
            if (b[i] != SYNC) { i++; while (i + 188 < n && !(b[i] == SYNC && b[i + 188] == SYNC)) i++; continue }
            // Champ d'adaptation avec horloge (PCR).
            if (b[i + 3].toInt() and 0x20 != 0 && (b[i + 4].toInt() and 0xFF) >= 7 && b[i + 5].toInt() and 0x10 != 0) {
                fun u(k: Int) = b[i + k].toLong() and 0xFF
                val base = (u(6) shl 25) or (u(7) shl 17) or (u(8) shl 9) or (u(9) shl 1) or (u(10) shr 7)
                hit = longArrayOf(from + i, base * 300L + (((u(10) and 1L) shl 8) or u(11)))
                if (!last) return hit
            }
            i += 188
        }
        return hit
    }

    // read(position, tampon, début dans le tampon) : octets lus.
    fun scan(size: Long, read: (Long, ByteArray, Int) -> Int): TsMap? {
        if (size < 188L * 200) return null
        val head = ByteArray(188 * 5)
        if (read(0L, head, 0) < head.size || (0 until 188).none { o -> (0 until 4).all { head[o + it * 188] == SYNC } }) return null
        val first = clock(read, 0L, 4_000_000, size) ?: return null
        val step = (size / 220).coerceIn(700_000L, 48_000_000L)
        val pts = ArrayList<LongArray>()
        pts.add(first)
        var p = first[0] + step
        while (p < size - 400_000L) { clock(read, p, 600_000, size)?.let { if (it[0] > pts.last()[0]) pts.add(it) }; p += step }
        val tail = clock(read, (size - 2_000_000L).coerceAtLeast(first[0] + 188), 2_000_000, size, last = true)
        if (tail != null && tail[0] > pts.last()[0]) pts.add(tail)
        if (pts.size < 2) return null
        fun gap(a: LongArray, b: LongArray): Long { val d = b[1] - a[1]; return if (d < -WRAP / 2) d + WRAP else d }
        // Débit normal du fichier (horloge par octet), pour reconnaître un saut d'horloge.
        val rates = (1 until pts.size).map { gap(pts[it - 1], pts[it]).toDouble() / (pts[it][0] - pts[it - 1][0]) }.filter { it > 0 }.sorted()
        if (rates.isEmpty()) return null
        val rate = rates[rates.size / 2]
        // Même horloge entre a et b ? (le débit varie : large marge, plus 3 s)
        fun joined(a: LongArray, b: LongArray): Boolean { val d = gap(a, b); return d >= 0 && d <= (b[0] - a[0]) * rate * 4 + 15 * SEC }
        val at = ArrayList<Long>(); val tm = ArrayList<Long>(); val br = ArrayList<Long>(); val en = ArrayList<Long>()
        at.add(0L); tm.add(0L)
        var t = 0L
        var prev = first
        fun add(x: LongArray, dt: Long) { t += dt.coerceAtLeast(0L); at.add(x[0]); tm.add(t); prev = x }
        add(first, (first[0] * rate).toLong())
        fun walk(b: LongArray, depth: Int) {
            if (joined(prev, b)) { add(b, gap(prev, b)); return }
            // Un saut d'horloge entre les deux : on resserre jusqu'à l'endroit exact (il peut y en avoir plusieurs).
            if (b[0] - prev[0] > 400_000L && depth < 24) {
                val m = clock(read, prev[0] + (b[0] - prev[0]) / 2, 600_000, size)
                if (m != null && m[0] > prev[0] && m[0] < b[0]) { walk(m, depth + 1); walk(b, depth + 1); return }
            }
            // D'une horloge à la suivante (au plus toutes les 0,1 s en temps normal), jusqu'au saut.
            var a = b
            while (true) {
                val n = clock(read, prev[0] + 188, 1_500_000, size) ?: break
                if (n[0] >= b[0]) break
                val g = gap(prev, n)
                if (g < 0 || g > 5 * SEC) { a = n; break }
                add(n, g)
            }
            // Pas de saut trouvé : juste un passage à faible débit.
            if (a[0] == b[0]) { val g = gap(prev, b); if (g in 0..5 * SEC) { add(b, g); return } }
            br.add(a[0]); en.add(prev[0] + 188)
            add(a, ((a[0] - prev[0]) * rate).toLong())
            if (a[0] < b[0]) walk(b, depth + 1)
        }
        for (k in 1 until pts.size) if (pts[k][0] > prev[0]) walk(pts[k], 0)
        val end = t + ((size - prev[0]) * rate).toLong()
        at.add(size); tm.add(end)
        // Le lecteur s'en sort tout seul : une seule horloge, visible tout au début et tout à la fin.
        val plain = br.isEmpty() && first[0] < NEAR - 188 && clock(read, size - NEAR, NEAR.toInt(), size) != null
        return TsMap(at.toLongArray(), LongArray(tm.size) { tm[it] / 27L }, br.toLongArray(), en.toLongArray(), end / 27L, plain)
    }

    private fun map(ctx: Context, uri: Uri): TsMap? {
        val disk = uri.scheme.isNullOrEmpty() || uri.scheme == "file"
        if (!disk && uri.scheme != "content") return null
        return try {
            val fd = (if (disk) ParcelFileDescriptor.open(java.io.File(uri.path ?: return null), ParcelFileDescriptor.MODE_READ_ONLY)
                else ctx.contentResolver.openFileDescriptor(uri, "r")) ?: return null
            fd.use { f ->
                val size = Os.fstat(f.fileDescriptor).st_size
                val key = "$uri|$size"
                cache[key] ?: scan(size) { pos, b, o -> Os.pread(f.fileDescriptor, b, o, b.size - o, pos) }?.also { cache[key] = it }
            }
        } catch (e: Exception) { null }
    }

    // Lecture des enregistrements : notre ligne de temps quand il la faut, sinon exactement comme avant.
    // (appelé par le lecteur sur son propre fil : l'écran n'attend pas)
    fun extractors(ctx: Context): ExtractorsFactory {
        val app = ctx.applicationContext
        val std = DefaultExtractorsFactory()
        return object : ExtractorsFactory {
            override fun createExtractors(): Array<Extractor> = std.createExtractors()
            override fun createExtractors(uri: Uri, responseHeaders: Map<String, List<String>>): Array<Extractor> {
                val m = map(app, uri)
                return if (m == null || m.plain) std.createExtractors(uri, responseHeaders) else arrayOf(RecTsExtractor(m))
            }
        }
    }

    private const val SYNC: Byte = 0x47
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
// Lit le fichier connexion par connexion : à chaque saut d'horloge, les heures sont recalées sur notre ligne de temps.
private class RecTsExtractor(private val map: TsMap) : Extractor {
    private val adj = TimestampAdjuster(0L)
    private val ts = TsExtractor(
        TsExtractor.MODE_SINGLE_PMT, adj,
        DefaultTsPayloadReaderFactory(DefaultTsPayloadReaderFactory.FLAG_ALLOW_NON_IDR_KEYFRAMES or DefaultTsPayloadReaderFactory.FLAG_DETECT_ACCESS_UNITS)
    )
    private var cut = map.next(0L)
    private var part: Part? = null

    // Le fichier vu jusqu'au prochain saut d'horloge ; sans longueur : le lecteur ne cherche pas la durée lui-même.
    private inner class Part(val i: ExtractorInput) : ExtractorInput by i {
        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            val left = (cut?.first ?: Long.MAX_VALUE) - i.position
            return if (left <= 0L) C.RESULT_END_OF_INPUT else i.read(buffer, offset, minOf(length.toLong(), left).toInt())
        }
        override fun getLength(): Long = C.LENGTH_UNSET.toLong()
    }

    override fun sniff(input: ExtractorInput): Boolean = true

    override fun init(output: ExtractorOutput) {
        ts.init(object : ExtractorOutput by output {
            override fun seekMap(seekMap: SeekMap) {
                output.seekMap(object : SeekMap {
                    override fun isSeekable(): Boolean = true
                    override fun getDurationUs(): Long = map.duration
                    override fun getSeekPoints(timeUs: Long): SeekMap.SeekPoints {
                        // 4 s plus tôt : de quoi trouver une image complète avant le moment demandé.
                        val p = map.posAt((timeUs - 4_000_000L).coerceAtLeast(0L))
                        return SeekMap.SeekPoints(SeekPoint(map.timeAt(p), p))
                    }
                })
            }
        })
    }

    override fun read(input: ExtractorInput, seekPosition: PositionHolder): Int {
        val p = part?.takeIf { it.i === input } ?: Part(input).also { part = it }
        val r = ts.read(p, seekPosition)
        val c = cut
        if (r == Extractor.RESULT_END_OF_INPUT && c != null && input.position >= c.first) {
            // Fin d'une connexion : la suivante continue juste après sur la même ligne de temps.
            input.skipFully((c.second - input.position).toInt())
            place(c.second)
            return Extractor.RESULT_CONTINUE
        }
        if (r == Extractor.RESULT_SEEK) place(seekPosition.position)
        return r
    }

    private fun place(pos: Long) {
        val t = map.timeAt(pos)
        cut = map.next(pos)
        ts.seek(pos, t)
        adj.reset(t)
    }

    override fun seek(position: Long, timeUs: Long) { place(position) }
    override fun release() { ts.release() }
}
