package com.example.iptvtv

import java.io.InputStream

// Répare au passage les petites fautes des guides XMLTV, pour qu'une seule erreur ne fasse pas perdre tout le guide :
// « & » seul, entités HTML (&nbsp; &eacute;…), « < » seul, balises de mise en forme (<b>, <br>), caractères interdits,
// et texte avant le début. Le reste passe tel quel, octet par octet (UTF-8, ISO-8859-1, Windows-1252…).
class XmlFix(private val src: InputStream) : InputStream() {
    private val b = ByteArray(65536)
    private var p = 0
    private var e = 0
    private var eof = false
    private var out = NONE          // à rendre avant de continuer
    private var outAt = 0
    private var begun = false
    private var raw = false         // UTF-16 : rien n'est touché
    private var cdata = false

    // Au moins n octets d'avance (moins à la fin du fichier).
    private fun has(n: Int): Boolean {
        while (e - p < n && !eof) {
            if (p > 0) { System.arraycopy(b, p, b, 0, e - p); e -= p; p = 0 }
            val r = src.read(b, e, b.size - e)
            if (r < 0) eof = true else e += r
        }
        return e - p >= n
    }

    override fun read(): Int { val x = ByteArray(1); return if (read(x, 0, 1) < 0) -1 else x[0].toInt() and 0xFF }
    override fun close() = src.close()

    private fun start() {
        begun = true
        has(4)
        if (e - p >= 2) {
            val x = b[p].toInt() and 0xFF; val y = b[p + 1].toInt() and 0xFF
            if ((x == 0xFE && y == 0xFF) || (x == 0xFF && y == 0xFE) || x == 0 || y == 0) { raw = true; return }
        }
        while (has(1) && b[p] != LT) p++
    }

    override fun read(d: ByteArray, off: Int, len: Int): Int {
        if (len == 0) return 0
        if (!begun) start()
        var n = 0
        while (n < len) {
            if (outAt < out.size) { d[off + n++] = out[outAt++]; continue }
            if (p >= e) { if (n > 0) return n; if (!has(1)) return -1 }
            val c = b[p]
            if (raw) { d[off + n++] = c; p++; continue }
            if (c in 0..31 && c != TAB && c != LF && c != CR) { p++; continue }
            if (cdata) {
                if (c == CLOSE && has(3) && b[p + 1] == CLOSE && b[p + 2] == GT) { cdata = false; give(END); p += 3 }
                else { d[off + n++] = c; p++ }
            } else if (c == AMP) amp()
            else if (c == LT) tag()
            else { d[off + n++] = c; p++ }
        }
        return n
    }

    private fun give(x: ByteArray) { out = x; outAt = 0 }

    private fun amp() {
        has(12)
        var i = p + 1
        while (i < e && i < p + 11 && (b[i] == HASH || letter(b[i]) || b[i] in N0..N9)) i++
        if (i < e && i > p + 1 && b[i] == SEMI) {
            val w = String(b, p + 1, i - p - 1, Charsets.ISO_8859_1)
            val code = if (w[0] == '#') (if (w.length > 1 && (w[1] == 'x' || w[1] == 'X')) w.drop(2).toIntOrNull(16) else w.drop(1).toIntOrNull()) else if (w in BASE) 0 else HTML[w]
            if (w in BASE) { give(ONLY_AMP); p++; return }
            if (code != null) {
                p = i + 1
                val ok = code == 9 || code == 10 || code == 13 || code in 32..0xD7FF || code in 0xE000..0xFFFD || code in 0x10000..0x10FFFF
                give(if (ok) "&#$code;".toByteArray() else NONE)
                return
            }
        }
        give(AMP_OUT); p++
    }

    private fun tag() {
        has(24)
        val left = e - p
        if (left >= 9 && CD.indices.all { b[p + it] == CD[it] }) { cdata = true; give(CD); p += 9; return }
        if (left < 2) { p++; return }                      // « < » tout à la fin
        val x = b[p + 1]
        if (x == BANG || x == ASK) { give(ONLY_LT); p++; return }
        var i = p + (if (x == SLASH) 2 else 1)
        val s = i
        var h = 7
        while (i < e && i < p + 22 && (letter(b[i]) || b[i] in N0..N9 || b[i] == DASH || b[i] == COLON || b[i] == UND)) { h = h * 31 + (b[i].toInt() or 32); i++ }
        val name = i > s && letter(b[s]) && i < e && (b[i] == GT || b[i] == SLASH || b[i] == 32.toByte() || b[i] == LF || b[i] == CR || b[i] == TAB)
        if (!name) { give(LT_OUT); p++; return }
        if (KNOWN.binarySearch(h) >= 0) { give(ONLY_LT); p++; return }
        // Balise inconnue (<b>, <br/>…) : seulement la balise est retirée, son texte reste.
        p = i
        while (has(1) && b[p] != GT && b[p] != LT) p++
        if (has(1) && b[p] == GT) p++
    }

    private fun letter(c: Byte) = c in 65..90 || c in 97..122

    companion object {
        private const val LT: Byte = 60
        private const val GT: Byte = 62
        private const val AMP: Byte = 38
        private const val SEMI: Byte = 59
        private const val HASH: Byte = 35
        private const val SLASH: Byte = 47
        private const val BANG: Byte = 33
        private const val ASK: Byte = 63
        private const val DASH: Byte = 45
        private const val COLON: Byte = 58
        private const val UND: Byte = 95
        private const val CLOSE: Byte = 93
        private const val N0: Byte = 48
        private const val N9: Byte = 57
        private const val TAB: Byte = 9
        private const val LF: Byte = 10
        private const val CR: Byte = 13
        private val NONE = ByteArray(0)
        private val CD = "<![CDATA[".toByteArray()
        private val END = "]]>".toByteArray()
        private val ONLY_AMP = "&".toByteArray()
        private val ONLY_LT = "<".toByteArray()
        private val AMP_OUT = "&amp;".toByteArray()
        private val LT_OUT = "&lt;".toByteArray()
        private val BASE = setOf("amp", "lt", "gt", "quot", "apos")
        private val KNOWN: IntArray = ("tv channel display-name icon url programme title sub-title desc credits director actor writer adapter producer composer editor " +
            "presenter commentator guest date category keyword language orig-language length country episode-num video present colour aspect quality audio stereo " +
            "previously-shown premiere last-chance new subtitles rating value star-rating review image live").split(" ")
            .map { w -> var h = 7; for (c in w) h = h * 31 + (c.code or 32); h }.toIntArray().also { it.sort() }
        // Entités HTML : 160 à 255 dans l'ordre, puis les plus courantes.
        private val HTML: Map<String, Int> = HashMap<String, Int>().apply {
            ("nbsp iexcl cent pound curren yen brvbar sect uml copy ordf laquo not shy reg macr deg plusmn sup2 sup3 acute micro para middot cedil sup1 ordm raquo " +
                "frac14 frac12 frac34 iquest Agrave Aacute Acirc Atilde Auml Aring AElig Ccedil Egrave Eacute Ecirc Euml Igrave Iacute Icirc Iuml ETH Ntilde Ograve " +
                "Oacute Ocirc Otilde Ouml times Oslash Ugrave Uacute Ucirc Uuml Yacute THORN szlig agrave aacute acirc atilde auml aring aelig ccedil egrave eacute " +
                "ecirc euml igrave iacute icirc iuml eth ntilde ograve oacute ocirc otilde ouml divide oslash ugrave uacute ucirc uuml yacute thorn yuml")
                .split(" ").forEachIndexed { i, w -> put(w, 160 + i) }
            put("OElig", 338); put("oelig", 339); put("Scaron", 352); put("scaron", 353); put("Yuml", 376); put("ndash", 8211); put("mdash", 8212)
            put("lsquo", 8216); put("rsquo", 8217); put("sbquo", 8218); put("ldquo", 8220); put("rdquo", 8221); put("bdquo", 8222); put("bull", 8226)
            put("hellip", 8230); put("euro", 8364); put("trade", 8482)
        }
    }
}

// Heure XMLTV : « 20261227143000 +0100 », mais aussi sans secondes, sans fuseau (= UTC, comme le dit le format), « +01:00 »,
// fuseau collé, « 2026-12-27T14:30:00Z », ou un nom de fuseau (CET). 0 = illisible.
fun xmltvTime(s0: String?): Long {
    val s = s0?.trim().orEmpty()
    if (s.length < 8) return 0L
    val iso = s.length >= 10 && s[4] == '-' && s[7] == '-'
    val v = IntArray(14)
    var n = 0
    var i = 0
    while (i < s.length && n < 14) {
        val c = s[i]
        if (c in '0'..'9') v[n++] = c - '0'
        else if (!(iso && (i == 4 || i == 7 || i == 10 || i == 13 || i == 16))) break
        i++
    }
    if (n < 8 || n % 2 != 0) return 0L
    fun two(k: Int) = v[k] * 10 + v[k + 1]
    val y = two(0) * 100 + two(2); val mo = two(4); val d = two(6)
    val h = two(8); val mi = two(10); val sec = two(12)
    if (y < 1970 || mo !in 1..12 || d !in 1..31 || h > 24 || mi > 59 || sec > 60) return 0L
    if (i < s.length && s[i] == '.') { i++; while (i < s.length && s[i] in '0'..'9') i++ }
    // Jours depuis 1970.
    val yy = if (mo <= 2) y - 1 else y
    val era = yy / 400; val yoe = yy - era * 400
    val doy = (153 * (mo + (if (mo > 2) -3 else 9)) + 2) / 5 + d - 1
    val days = era * 146097L + (yoe * 365 + yoe / 4 - yoe / 100 + doy) - 719468L
    val utc = ((days * 24 + h) * 60 + mi) * 60000L + sec * 1000L
    val z = s.substring(i).trim()
    if (z.isEmpty()) return utc
    if (z[0] == '+' || z[0] == '-') {
        val g = z.drop(1).takeWhile { it in '0'..'9' || it == ':' }.replace(":", "")
        val m = when (g.length) {
            1, 2 -> g.toInt() * 60
            3 -> g.take(1).toInt() * 60 + g.drop(1).toInt()
            4 -> g.take(2).toInt() * 60 + g.drop(2).toInt()
            else -> return utc
        }
        return utc - (if (z[0] == '+') m else -m) * 60000L
    }
    if (z == "Z" || z == "UTC" || z == "GMT") return utc
    val tz = java.util.TimeZone.getTimeZone(z.takeWhile { it.isLetter() || it == '/' || it == '_' })
    return utc - tz.getOffset(utc - tz.rawOffset)
}
