package com.example.iptvtv

import android.content.Context
import android.util.JsonReader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL

// Logos automatiques : dépôt GitHub tv-logo/tv-logos (un dossier par pays).
object LogoDb {
    private const val RAW = "https://raw.githubusercontent.com/tv-logo/tv-logos/main/"
    private const val TREE = "https://api.github.com/repos/tv-logo/tv-logos/git/trees/main?recursive=1"
    // Deuxième source : picons_dobleM (dossier "icon", chaînes espagnoles surtout).
    private const val RAW2 = "https://raw.githubusercontent.com/davidmuma/picons_dobleM/master/"
    private const val TREE2 = "https://api.github.com/repos/davidmuma/picons_dobleM/git/trees/master?recursive=1"
    // Troisième source : picons/picons (nom de chaîne -> logo via build-source/utf8snp.index ; fichiers dans build-source/logos).
    private const val RAW3 = "https://raw.githubusercontent.com/picons/picons/master/"
    private const val TREE3 = "https://api.github.com/repos/picons/picons/git/trees/master?recursive=1"
    // Lignes picons dans la liste : "pc<TAB>nom de chaîne<TAB>adresse du logo".
    private fun isPc(p: String) = p.startsWith("pc\t")
    private fun pcName(p: String) = p.split('\t').getOrElse(1) { "" }
    private fun pcUrl(p: String) = p.split('\t').getOrElse(2) { "" }
    private fun rawOf(p: String): String = if (isPc(p)) pcUrl(p) else (if (p.startsWith("icon/")) RAW2 else RAW) + p.replace(" ", "%20")
    private val FOLDERS = mapOf("UK" to "united-kingdom", "FR" to "france", "ES" to "spain", "BE" to "belgium", "PT" to "portugal", "DE" to "germany")
    private val SUFFIX = Regex("-(uk|gb|fr|es|ie|be|pt|de)$")

    // Logos de l'utilisateur d'abord (LogoPacks.kt), puis les logos intégrés.
    suspend fun paths(ctx: Context, force: Boolean): List<String> = LogoPacks.lines(ctx) + builtIn(ctx, force)

    // Ligne d'un dossier de l'utilisateur : « pk, n° du dossier, son nom, nom du logo, adresse, sous-dossier ».
    private fun isPk(p: String) = p.startsWith("pk\t")
    private fun pk(p: String, i: Int) = p.split('\t').getOrElse(i) { "" }

    // Meilleur logo de ces dossiers pour chaque chaîne : le premier dossier qui l'a ; dedans, le même pays, puis sans pays, puis un autre.
    fun matchPacks(all: List<Channel>, g: Cfg, lines: List<String>): Map<Int, String> {
        class L(val code: String, val url: String)
        val packs = LinkedHashMap<String, HashMap<String, ArrayList<L>>>()
        for (p in lines) {
            if (!isPk(p)) continue
            val f = p.split('\t'); if (f.size < 5) continue
            val name = f[3].lowercase()
            val end = SUFFIX.find(name)?.groupValues?.get(1).orEmpty()
            val dirs = f.getOrElse(5) { "" }.lowercase().split('/')
            val code = if (end.isNotEmpty()) (if (end == "gb") "UK" else end.uppercase()) else FOLDERS.entries.firstOrNull { it.value in dirs || it.key.lowercase() in dirs }?.key.orEmpty()
            val k = lk(name.replace(SUFFIX, "").replace('_', ' '))
            if (k.isNotEmpty()) packs.getOrPut(f[1]) { HashMap() }.getOrPut(k) { ArrayList(1) }.add(L(code, f[4]))
        }
        if (packs.isEmpty()) return emptyMap()
        val prefixes = detectPrefixes(all)
        val out = HashMap<Int, String>()
        for (c in all) {
            val code = countryOf(c.cat, g)
            val keys = listOf(lk(stripPrefixes(c.name, prefixes)), lk(c.name), lk(c.name.substringAfterLast('|').substringAfterLast(':')), lk(bareName(c.name, prefixes))).filter { it.isNotEmpty() }.distinct()
            val l = packs.values.firstNotNullOfOrNull { m -> keys.firstNotNullOfOrNull { m[it] } } ?: continue
            out[c.id] = (l.firstOrNull { it.code == code && code.isNotEmpty() } ?: l.firstOrNull { it.code.isEmpty() } ?: l.first()).url
        }
        return out
    }

    // Liste des fichiers .png des dossiers UK / France / Spain, gardée 7 jours dans le cache de l'application.
    suspend fun builtIn(ctx: Context, force: Boolean): List<String> = withContext(Dispatchers.IO) {
        val f = File(ctx.cacheDir, "tvlogos3.txt")
        if (!force && f.exists() && System.currentTimeMillis() - f.lastModified() < 7L * 24 * 3600 * 1000) {
            val l = f.readLines().filter { it.isNotBlank() }
            if (l.isNotEmpty()) return@withContext l
        }
        val out = ArrayList<String>()
        try { fetchTree(TREE) { p -> if (p.endsWith(".png") && FOLDERS.values.any { p.startsWith("countries/$it/") }) out.add(p) } } catch (e: Exception) { }
        try { fetchTree(TREE2) { p -> if (p.endsWith(".png", true) && p.startsWith("icon/")) out.add(p) } } catch (e: Exception) { }
        try { out.addAll(picons()) } catch (e: Exception) { }
        if (out.isNotEmpty()) f.writeText(out.joinToString("\n"))
        out
    }

    // picons/picons : meilleur fichier par logo (PNG avant SVG ; version "default" d'abord), puis l'index nom -> logo.
    private fun picons(): List<String> {
        val best = HashMap<String, Pair<Int, String>>()
        fetchTree(TREE3) { p ->
            if (!p.startsWith("build-source/logos/")) return@fetchTree
            val fn = p.substringAfterLast('/')
            val ext = fn.substringAfterLast('.', "").lowercase()
            if (ext != "png" && ext != "svg") return@fetchTree
            val logo = fn.substringBefore('.')
            val variant = fn.removeSuffix(".$ext").substringAfter('.', "default")
            val vr = when (variant) { "default" -> 0; "light" -> 1; "white" -> 2; "dark" -> 3; else -> 4 }
            val rank = (if (ext == "png") 0 else 10) + vr
            val old = best[logo]
            if (old == null || rank < old.first) best[logo] = rank to (RAW3 + p.replace(" ", "%20"))
        }
        if (best.isEmpty()) return emptyList()
        val c = URL(RAW3 + "build-source/utf8snp.index").openConnection() as HttpURLConnection
        c.connectTimeout = 20000
        c.readTimeout = 60000
        c.setRequestProperty("User-Agent", "EliteTV")
        val out = ArrayList<String>()
        c.inputStream.bufferedReader(Charsets.UTF_8).useLines { lines ->
            for (line in lines) {
                val i = line.lastIndexOf('=')
                if (i <= 0) continue
                val name = line.substring(0, i).trim()
                val url = best[line.substring(i + 1).trim()]?.second ?: continue
                if (name.isNotEmpty() && '\t' !in name) out.add("pc\t$name\t$url")
            }
        }
        return out
    }

    fun fetchTree(url: String, onPath: (String) -> Unit) {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 20000
        c.readTimeout = 60000
        c.setRequestProperty("User-Agent", "EliteTV")
        c.setRequestProperty("Accept", "application/vnd.github+json")
        JsonReader(InputStreamReader(c.inputStream, "UTF-8")).use { r ->
            r.beginObject()
            while (r.hasNext()) {
                if (r.nextName() == "tree") {
                    r.beginArray()
                    while (r.hasNext()) {
                        r.beginObject()
                        var p = ""
                        while (r.hasNext()) {
                            if (r.nextName() == "path") p = r.nextString() else r.skipValue()
                        }
                        r.endObject()
                        onPath(p)
                    }
                    r.endArray()
                } else r.skipValue()
            }
            r.endObject()
        }
    }

    private fun lk(s: String): String = mkey(numWords(s.replace("+", " plus ").replace("&", " and ")))

    // Recherche par nom : les logos dont le nom contient la requête (les plus proches d'abord).
    fun search(paths: List<String>, query: String, limit: Int = 40): List<Pair<String, String>> {
        val q = lk(query)
        if (q.isEmpty()) return emptyList()
        val hits = ArrayList<Triple<Int, String, String>>()
        for (p in paths) {
            val base = if (isPk(p)) pk(p, 3) else if (isPc(p)) pcName(p) else p.substringAfterLast('/').replace(Regex("\\.png$", RegexOption.IGNORE_CASE), "")
            val k = lk(base.lowercase().replace(SUFFIX, ""))
            if (k.contains(q)) {
                val folder = if (isPk(p)) pk(p, 2) else if (isPc(p)) "picons" else if (p.startsWith("icon/")) "dobleM" else (p.split('/').getOrNull(1) ?: "")
                hits.add(Triple(k.length, "$base  ($folder)", if (isPk(p)) pk(p, 4) else rawOf(p)))
            }
        }
        return hits.sortedBy { it.first }.take(limit).map { it.second to it.third }
    }

    // Associe chaque chaîne à un logo (même pays d'abord, puis les autres). onlyMissing : seulement celles sans logo.
    // Un logo choisi à la main n'est jamais remplacé.
    fun match(all: List<Channel>, g: Cfg, paths: List<String>, onlyMissing: Boolean): Map<Int, String> {
        val byC = HashMap<String, HashMap<String, String>>()
        val any = HashMap<String, String>()
        // Les picons passent après tv-logos et dobleM (seulement si aucun autre logo n'est trouvé).
        val pcs = ArrayList<Pair<String, String>>()
        for (p in paths) {
            if (isPk(p)) continue
            if (isPc(p)) { val k = lk(pcName(p)); if (k.isNotEmpty()) pcs.add(k to pcUrl(p)); continue }
            val parts = p.split('/')
            val dm = p.startsWith("icon/")
            if (!dm && parts.size < 3) continue
            val code = if (dm) null else (FOLDERS.entries.firstOrNull { it.value == parts[1] }?.key ?: continue)
            val base = parts.last().replace(Regex("\\.png$", RegexOption.IGNORE_CASE), "").lowercase().replace(SUFFIX, "")
            val k = lk(base)
            if (k.isEmpty()) continue
            val url = rawOf(p)
            if (code != null) byC.getOrPut(code) { HashMap() }.putIfAbsent(k, url)
            any.putIfAbsent(k, url)
        }
        for ((k, url) in pcs) any.putIfAbsent(k, url)
        val prefixes = detectPrefixes(all)
        val out = HashMap<Int, String>()
        for (c in all) {
            if (onlyMissing && c.icon.isNotBlank()) continue
            if (!(g.ov[c.id]?.logo).isNullOrBlank()) continue
            val code = countryOf(c.cat, g)
            val bare = stripPrefixes(c.name, prefixes)
            val tail = c.name.substringAfterLast('|').substringAfterLast(':')
            val keys = listOf(lk(bare), lk(c.name), lk(tail), lk(bareName(c.name, prefixes))).filter { it.isNotEmpty() }.distinct()
            val m = byC[code]
            val hit = keys.firstNotNullOfOrNull { m?.get(it) } ?: keys.firstNotNullOfOrNull { any[it] }
            if (hit != null) out[c.id] = hit
        }
        return out
    }
}

fun setLogos(ov: Map<Int, Ov>, m: Map<Int, String>): Map<Int, Ov> {
    val r = HashMap(ov)
    for ((id, url) in m) r[id] = (r[id] ?: Ov()).copy(logo = url)
    return r
}
