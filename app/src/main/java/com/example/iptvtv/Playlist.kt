package com.example.iptvtv

// « Export as a playlist » : les chaînes visibles dans un fichier M3U, toutes ou celles d'un seul pays.
internal object Playlist {
    fun pick(all: List<Channel>, g: Cfg, co: String): List<Channel> {
        val memo = HashMap<String, String>()      // pays par catégorie, calculé une fois
        return all.filter { !it.hidden && it.url.isNotBlank() && (co.isEmpty() || memo.getOrPut(it.cat) { countryOf(it.cat, g) } == co) }
    }

    // Pays présents (dans l'ordre de l'app) avec leur nombre de chaînes visibles.
    fun counts(all: List<Channel>, g: Cfg): List<Pair<String, Int>> {
        val n = pick(all, g, "").groupingBy { it.cat }.eachCount().entries.groupBy({ countryOf(it.key, g) }, { it.value }).mapValues { it.value.sum() }
        return countryOrder(n.keys, g).map { it to n.getValue(it) }
    }

    fun file(country: String): String {
        val s = country.replace(Regex("[^\\p{L}\\p{N} _-]"), " ").replace(Regex("\\s+"), " ").trim()
        return if (s.isEmpty()) "playlist.m3u" else "playlist $s.m3u"
    }

    fun text(l: List<Channel>): String {
        fun q(t: String) = t.replace("\"", "'").replace("\n", " ")
        val sb = StringBuilder("#EXTM3U\n")
        for (c in l) {
            val su = StreamHdr.split(c.url)
            sb.append("#EXTINF:-1 tvg-id=\"").append(q(c.epgId)).append("\" tvg-name=\"").append(q(c.name))
                .append("\" tvg-logo=\"").append(q(c.icon)).append("\" group-title=\"").append(q(c.cat)).append("\",")
                .append(q(c.name)).append('\n')
            su.second["User-Agent"]?.let { sb.append("#EXTVLCOPT:http-user-agent=").append(q(it)).append('\n') }
            su.second["Referer"]?.let { sb.append("#EXTVLCOPT:http-referrer=").append(q(it)).append('\n') }
            sb.append(su.first).append('\n')
        }
        return sb.toString()
    }
}
