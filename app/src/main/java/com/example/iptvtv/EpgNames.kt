package com.example.iptvtv

// Noms abrégés des guides (epgshare, Sky…) : « SkySp.PL.HD.uk », « Disc.Science.uk », « U.and.alibi.HD.uk », « Sky.Thriller.HD.uk »…
// Chaque nom, côté guide comme côté chaîne, est écrit en entier de la même façon, puis réduit à une clé.
object EpgNames {
    private val END = Regex("\\.[A-Za-z]{2,3}(?:@\\w+)?$")
    private val CAMEL = Regex("(?<=[a-z])(?=[A-Z])|(?<=[A-Z])(?=[A-Z][a-z])|(?<=[a-z])(?=\\d)")
    private val ACC = Regex("\\p{Mn}+")
    private val SEP = Regex("[^\\p{L}\\p{N}+&]+")
    private val SP = Regex("\\s+")
    private val TAGS = Regex("\\b(?:sd|hd|fhd|uhd|qhd|4k|8k|hevc|h ?26[45]|x26[45]|\\d{2,3} ?fps|fps|backup|raw|hq|lq|1080[pi]?|720p?|2160p?|vip)\\b")

    // Dans cet ordre, sur un texte en minuscules, un seul espace entre les mots, « One » déjà écrit « 1 ».
    private val WORDS = listOf(
        "\\buhd ?(\\d)\\b" to "ultra $1", "\\bultra hd\\b" to "ultra",
        "\\bcrime ?(?:plus|and)? ?inv(?:estigation)?\\b" to "crime investigation",
        "\\bsky ?sp\\b" to "sky sport", "\\bsports\\b" to "sport",
        "\\bsky sport pl\\b" to "sky sport premier league", "\\bmain ev\\b" to "main event", "\\bf ?ball\\b" to "football", "\\bbox ?off\\b" to "box office",
        "\\bsky cinema premier\\b" to "sky cinema premiere", "\\bsc fi\\b|\\bscifi\\b" to "sci fi", "\\bsci fi hor\\b" to "sci fi horror",
        "\\bdisc\\b" to "discovery", "\\bdiscovery sci\\b" to "discovery science", "\\bdiscovery channel\\b" to "discovery", "\\bplnt\\b" to "planet", "\\bnetwrk\\b" to "network",
        "\\bcartoon net\\b|\\bcn\\b" to "cartoon network", "\\bcomedy ?cent\\b" to "comedy central", "\\bcomedy ?xtra\\b" to "comedy central extra", "\\bxtra\\b" to "extra",
        "\\bnat ?geo\\b" to "national geographic", "\\bnational geographic channel\\b" to "national geographic",
        "\\bbbc rb\\b" to "bbc red button", "\\bbbc news 24\\b" to "bbc news", "\\bbbc 2 england\\b" to "bbc 2",
        "\\bbbc ([12]) ci\\b" to "bbc $1 channel islands", "\\bbbc ([12]) e mid(?:s|lands)?\\b" to "bbc $1 east midlands", "\\bbbc ([12]) lon\\b" to "bbc $1 london",
        "\\bbbc ([12]) (?:ne|north east) (?:c|cumbria)\\b" to "bbc $1 north east cumbria", "\\bbbc ([12]) ni\\b" to "bbc $1 northern ireland", "\\bbbc ([12]) n west\\b" to "bbc $1 north west",
        "\\bbbc ([12]) scot\\b" to "bbc $1 scotland", "\\bbbc ([12]) s east\\b" to "bbc $1 south east", "\\bbbc ([12]) sth\\b" to "bbc $1 south", "\\bbbc ([12]) s west\\b" to "bbc $1 south west",
        "\\bbbc ([12]) wal\\b" to "bbc $1 wales", "\\bbbc ([12]) (?:wm|w mid(?:s|lands)?)\\b" to "bbc $1 west midlands",
        "\\bbbc ([12]) yorks\\b" to "bbc $1 yorkshire"
    ).map { Regex(it.first) to it.second }
    // Morceau sans lequel la règle ne peut rien changer : la plupart des noms ne passent par aucune (longues listes).
    private val NEED = listOf("uhd", "ultra", "inv", "sp", "sports", " pl", "main ev", "ball", "box", "premier", "fi", "hor", "disc", "sci", "discovery channel", "plnt", "netwrk",
        "c", "cent", "xtra", "xtra", "geo", "geographic channel", "bbc rb", "bbc news 24", "bbc 2 england", " ci", " e mid", " lon", "bbc", " ni", " n west", " scot", " s east", " sth", " s west",
        " wal", "bbc", " yorks")
    init { check(NEED.size == WORDS.size) }

    // Chaînes de cinéma de Sky que ces guides écrivent sans « Cinema ». Pas « Comedy » : Sky Comedy est une autre chaîne.
    private val SKY_FILM = Regex("^sky cinema (action|adventure|animation|drama|family|greats|hits|mega hits|premiere|sci fi horror|select|thriller|valentine)\\b")

    private fun full(s: String): String {
        var t = java.text.Normalizer.normalize(CAMEL.replace(s, " "), java.text.Normalizer.Form.NFD).replace(ACC, "").lowercase()
        t = SEP.replace(t, " ").replace("&", " and ").replace("+", " plus ")
        t = SP.replace(numWords(t), " ").trim()
        t = BBC.replace(t, "bbc $1"); t = YORKS.replace(t, "$1 yorkshire lincolnshire")
        // « UHD1 » est un nom, « UHD » une qualité.
        t = WORDS[0].first.replace(t, WORDS[0].second); t = WORDS[1].first.replace(t, WORDS[1].second)
        t = SP.replace(TAGS.replace(t, " ").replace(AND, " "), " ").trim()
        for (k in 2 until WORDS.size) if (NEED[k] in t) t = WORDS[k].first.replace(t, WORDS[k].second)
        return t
    }
    private val AND = Regex("\\b(?:and|et|y|und)\\b")
    private val BBC = Regex("\\bbbc(\\d)\\b")
    private val YORKS = Regex("\\b(bbc [12]) (?:y|yorks|yorkshire) and (?:l|lincs|lincolnshire)\\b")
    private fun k(t: String) = t.replace(" ", "")

    // Clé unique d'un nom, pour réunir les versions d'une chaîne.
    fun key(s: String): String {
        val t = full(s)
        return k(if (t.startsWith("u ") && t.length > 2) t.substring(2) else t)
    }
    private val UHD_N = Regex("(?i)\\bUHD ?(\\d)\\b")
    fun keepUhd(s: String): String = UHD_N.replace(s, "Ultra $1")

    // Clés d'une chaîne de guide.
    fun guide(name: String, id: String): Set<String> {
        val out = LinkedHashSet<String>()
        for (x in listOf(name, END.replace(id, ""))) {
            val t = full(x)
            if (t.isEmpty()) continue
            out.add(k(t))
            if (t.startsWith("u ") && t.length > 2) out.add(k(t.substring(2)))       // U&Alibi, U&Dave… : l'ancien nom
            if (t.endsWith(" tv") && t.length > 5) out.add(k(t.removeSuffix(" tv")))
        }
        return out
    }

    // Clés d'une chaîne de la playlist, de la plus sûre à la plus souple.
    fun channel(bare: String): List<String> {
        val t = full(bare)
        if (t.isEmpty()) return emptyList()
        val out = ArrayList<String>()
        out.add(k(t))
        if (SKY_FILM.containsMatchIn(t)) out.add(k(t.replaceFirst("sky cinema ", "sky ")))
        when (t) {
            "bbc 1" -> out.add("bbc1london")
            "5", "five" -> out.add("channel5")
            "bbc red button" -> out.add("bbcredbutton1")
            "discovery quest" -> out.add("quest")
        }
        if (t.startsWith("u ") && t.length > 2) out.add(k(t.substring(2)))
        if (t.endsWith(" tv") && t.length > 5) out.add(k(t.removeSuffix(" tv")))
        return out.distinct()
    }
}
