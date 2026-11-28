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
    private val FOLDERS = mapOf("UK" to "united-kingdom", "FR" to "france", "ES" to "spain")
    private val SUFFIX = Regex("-(uk|gb|fr|es|ie)$")

    // Liste des fichiers .png des dossiers UK / France / Spain, gardée 7 jours dans le cache de l'application.
    suspend fun paths(ctx: Context, force: Boolean): List<String> = withContext(Dispatchers.IO) {
        val f = File(ctx.cacheDir, "tvlogos.txt")
        if (!force && f.exists() && System.currentTimeMillis() - f.lastModified() < 7L * 24 * 3600 * 1000) {
            val l = f.readLines().filter { it.isNotBlank() }
            if (l.isNotEmpty()) return@withContext l
        }
        val out = ArrayList<String>()
        val c = URL(TREE).openConnection() as HttpURLConnection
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
                        if (p.endsWith(".png") && FOLDERS.values.any { p.startsWith("countries/$it/") }) out.add(p)
                    }
                    r.endArray()
                } else r.skipValue()
            }
            r.endObject()
        }
        if (out.isNotEmpty()) f.writeText(out.joinToString("\n"))
        out
    }

    private fun lk(s: String): String = mkey(numWords(s.replace("+", " plus ").replace("&", " and ")))

    // Recherche par nom : les logos dont le nom contient la requête (les plus proches d'abord).
    fun search(paths: List<String>, query: String, limit: Int = 40): List<Pair<String, String>> {
        val q = lk(query)
        if (q.isEmpty()) return emptyList()
        val hits = ArrayList<Triple<Int, String, String>>()
        for (p in paths) {
            val base = p.substringAfterLast('/').removeSuffix(".png")
            val k = lk(base.lowercase().replace(SUFFIX, ""))
            if (k.contains(q)) {
                val folder = p.split('/').getOrNull(1) ?: ""
                hits.add(Triple(k.length, "$base  ($folder)", RAW + p.replace(" ", "%20")))
            }
        }
        return hits.sortedBy { it.first }.take(limit).map { it.second to it.third }
    }

    // Associe chaque chaîne à un logo (même pays d'abord, puis les autres). onlyMissing : seulement celles sans logo.
    // Un logo choisi à la main n'est jamais remplacé.
    fun match(all: List<Channel>, g: Cfg, paths: List<String>, onlyMissing: Boolean): Map<Int, String> {
        val byC = HashMap<String, HashMap<String, String>>()
        val any = HashMap<String, String>()
        for (p in paths) {
            val parts = p.split('/')
            if (parts.size < 3) continue
            val code = FOLDERS.entries.firstOrNull { it.value == parts[1] }?.key ?: continue
            val base = parts.last().removeSuffix(".png").lowercase().replace(SUFFIX, "")
            val k = lk(base)
            if (k.isEmpty()) continue
            val url = RAW + p.replace(" ", "%20")
            byC.getOrPut(code) { HashMap() }.putIfAbsent(k, url)
            any.putIfAbsent(k, url)
        }
        val prefixes = detectPrefixes(all)
        val out = HashMap<Int, String>()
        for (c in all) {
            if (onlyMissing && c.icon.isNotBlank()) continue
            if (!(g.ov[c.id]?.logo).isNullOrBlank()) continue
            val code = countryOf(c.cat, g)
            val bare = stripPrefixes(c.name, prefixes)
            val tail = c.name.substringAfterLast('|').substringAfterLast(':')
            val keys = listOf(lk(bare), lk(c.name), lk(tail)).filter { it.isNotEmpty() }.distinct()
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
