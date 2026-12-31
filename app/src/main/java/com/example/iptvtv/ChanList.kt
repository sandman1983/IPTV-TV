package com.example.iptvtv

// « Apply a channel list » : les réglages d'un fichier M3U (ID du guide, logo, catégorie, ordre) posés sur les chaînes du fournisseur.
// Le fichier n'est pas une source : chaque chaîne y est retrouvée par son numéro (la fin de son lien), et les liens restent ceux du fournisseur.
object ChanList {
    class Row(val num: String, val name: String, val epg: String, val logo: String, val cat: String)
    // hits : chaîne de la liste et sa ligne, dans l'ordre du fichier. missing : numéros absents de la liste d'aujourd'hui.
    // other : numéros donnés depuis à une autre chaîne (le nom n'est plus le même), laissés de côté.
    class Plan(val hits: List<Pair<Channel, Row>>, val missing: Int, val other: Int)

    private val ATTR = Regex("([A-Za-z0-9_-]+)=\"([^\"]*)\"")
    private val NUM = Regex("/(\\d+)(?:\\.\\w{1,5})?(?:[?#|].*)?$")
    fun num(url: String): String = NUM.find(url.trim())?.groupValues?.get(1).orEmpty()

    fun read(lines: Sequence<String>): List<Row> {
        val out = LinkedHashMap<String, Row>()
        var inf: String? = null
        for (raw in lines) {
            val l = raw.removePrefix("\uFEFF").trim()
            if (l.startsWith("#EXTINF")) inf = l
            else if (l.isNotEmpty() && !l.startsWith("#")) {
                val i = inf ?: continue
                inf = null
                val n = num(l)
                if (n.isEmpty()) continue
                val a = ATTR.findAll(i).associate { it.groupValues[1].lowercase() to it.groupValues[2].trim() }
                val q = i.lastIndexOf('"')
                val comma = i.indexOf(',', if (q >= 0) q else 0)
                val name = (if (comma >= 0) i.substring(comma + 1).trim() else "").ifEmpty { a["tvg-name"].orEmpty() }
                out[n] = Row(n, name, a["tvg-id"].orEmpty(), a["tvg-logo"].orEmpty(), a["group-title"].orEmpty())
            }
        }
        return out.values.toList()
    }

    // xtream : les sources Xtream allumées. Sans aucune, toutes les chaînes comptent.
    // Deux fournisseurs peuvent avoir les mêmes numéros : celui dont les noms correspondent le mieux est gardé.
    fun plan(rows: List<Row>, all: List<Channel>, xtream: Set<String>): Plan {
        fun same(c: Channel, r: Row) = looseKey(c.name) == looseKey(r.name)
        var best: Map<String, Channel> = emptyMap()
        var top = -1
        for ((_, l) in all.filter { xtream.isEmpty() || it.src in xtream }.groupBy { it.src }) {
            val m = HashMap<String, Channel>(l.size * 2)
            for (c in l) num(StreamHdr.split(c.url).first).let { if (it.isNotEmpty()) m[it] = c }
            val n = rows.count { r -> m[r.num]?.let { same(it, r) } == true }
            if (n > top) { top = n; best = m }
        }
        val hits = ArrayList<Pair<Channel, Row>>()
        var missing = 0
        var other = 0
        for (r in rows) {
            val c = best[r.num]
            if (c == null) missing++ else if (!same(c, r)) other++ else hits.add(c to r)
        }
        return Plan(hits, missing, other)
    }

    // Une case vide du fichier ne change rien. Masquées, retirées, renommées : inchangées.
    // Ordre : les chaînes du fichier se partagent leurs propres places, les autres ne bougent pas.
    fun apply(g: Cfg, all: List<Channel>, p: Plan): Cfg {
        val ov = HashMap(g.ov)
        for ((c, r) in p.hits) {
            var o = ov[c.id] ?: Ov()
            if (r.epg.isNotEmpty()) o = o.copy(epg = r.epg)
            if (r.logo.isNotEmpty() && r.logo != c.icon) o = o.copy(logo = r.logo, inv = false)
            if (r.cat.isNotEmpty() && r.cat != c.cat) o = o.copy(cat = r.cat)
            ov[c.id] = o
        }
        val mine = p.hits.map { it.first.id }
        val set = mine.toHashSet()
        val next = mine.iterator()
        val order = all.map { if (it.id in set && next.hasNext()) next.next() else it.id }
        return g.copy(ov = ov, order = order)
    }
}
