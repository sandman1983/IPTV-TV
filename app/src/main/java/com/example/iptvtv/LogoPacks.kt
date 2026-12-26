package com.example.iptvtv

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

// Logos de l'utilisateur : dossiers GitHub (lien) et dossiers du disque (copiés dans l'app : ils restent quand le disque est débranché).
// Ils passent avant les logos intégrés ; un logo choisi à la main pour une chaîne n'est jamais remplacé.
class LogoPack(val id: String, val dir: Boolean, val name: String, val src: String, val n: Int)

object LogoPacks {
    private val EXT = setOf("png", "svg", "webp", "jpg", "jpeg")
    private const val WEEK = 7L * 24 * 3600 * 1000
    var list by mutableStateOf<List<LogoPack>>(emptyList()); private set
    private var ready = false
    class Bad(msg: String) : Exception(msg)

    private fun sp(c: Context) = c.getSharedPreferences("logopacks", 0)
    private fun root(c: Context) = File(c.filesDir, "logopacks").apply { mkdirs() }
    private fun index(c: Context, id: String) = File(root(c), "$id.txt")
    private fun folder(c: Context, id: String) = File(root(c), id)
    fun here(c: Context, p: LogoPack) = !p.dir || index(c, p.id).exists()

    fun load(c: Context, again: Boolean = false) {
        if (ready && !again) return
        ready = true
        list = try {
            val a = JSONArray(sp(c).getString("l", "[]"))
            (0 until a.length()).map { val o = a.getJSONObject(it); LogoPack(o.getString("i"), o.optBoolean("d"), o.optString("n"), o.optString("s"), o.optInt("c")) }
        } catch (e: Exception) { emptyList() }
    }
    private fun keep(c: Context, l: List<LogoPack>) {
        val a = JSONArray()
        for (p in l) a.put(JSONObject().put("i", p.id).put("d", p.dir).put("n", p.name).put("s", p.src).put("c", p.n))
        sp(c).edit().putString("l", a.toString()).apply()
        list = l
    }
    fun top(c: Context, p: LogoPack) = keep(c, listOf(p) + list.filter { it.id != p.id })

    private fun hex(s: String) = java.security.MessageDigest.getInstance("SHA-1").digest(s.toByteArray()).take(5).joinToString("") { "%02x".format(it.toInt() and 0xFF) }
    private fun put(c: Context, p: LogoPack): LogoPack {
        // Deux dossiers du même nom : numérotés, pour les distinguer.
        val old = list.firstOrNull { it.id == p.id }
        var nm = old?.name ?: p.name; var k = 2
        while (list.any { it.id != p.id && it.name == nm }) nm = "${p.name} ${k++}"
        val q = LogoPack(p.id, p.dir, nm, p.src, p.n)
        keep(c, if (old != null) list.map { if (it.id == p.id) q else it } else list + q)
        return q
    }

    // ---- Lien GitHub ----
    class Gh(val repo: String, val ref: String, val path: String)
    // Dépôt, dossier (/tree/), ou adresse « raw » d'un dossier. null = pas un lien GitHub utilisable.
    fun ghLink(link: String): Gh? {
        val t = link.trim().substringBefore('?').substringBefore('#').removePrefix("https://").removePrefix("http://").removePrefix("www.").trimEnd('/')
        val s = t.split('/').filter { it.isNotEmpty() }.map { try { java.net.URLDecoder.decode(it.replace("+", "%2B"), "UTF-8") } catch (e: Exception) { it } }
        if (s.size < 3) return null
        val repo = s[1] + "/" + s[2].removeSuffix(".git")
        return when (s[0].lowercase()) {
            "github.com" -> when {
                s.size == 3 -> Gh(repo, "HEAD", "")
                s[3] == "tree" && s.size >= 5 -> Gh(repo, s[4], s.drop(5).joinToString("/"))
                else -> null
            }
            "raw.githubusercontent.com" -> {
                val r = if (s.size > 5 && s[3] == "refs" && s[4] == "heads") s.drop(5) else s.drop(3)
                if (r.isNotEmpty() && isLogo(r.last())) null else Gh(repo, r.firstOrNull() ?: "HEAD", r.drop(1).joinToString("/"))
            }
            else -> null
        }
    }
    fun isLogo(f: String) = f.substringAfterLast('.', "").lowercase() in EXT

    private fun enc(p: String) = p.split('/').joinToString("/") { java.net.URLEncoder.encode(it, "UTF-8").replace("+", "%20") }

    private fun readGh(c: Context, id: String, g: Gh): Int {
        val out = ArrayList<String>()
        val at = if (g.path.isEmpty()) enc(g.ref) else enc(g.ref) + ":" + enc(g.path)
        val raw = "https://raw.githubusercontent.com/${g.repo}/${enc(g.ref)}/" + if (g.path.isEmpty()) "" else enc(g.path) + "/"
        try {
            LogoDb.fetchTree("https://api.github.com/repos/${g.repo}/git/trees/$at?recursive=1") { p ->
                if (isLogo(p) && '\t' !in p && '\n' !in p) out.add(line(p.substringAfterLast('/').substringBeforeLast('.'), raw + enc(p), g.path + "/" + p.substringBeforeLast('/', "")))
            }
        } catch (e: java.io.FileNotFoundException) { throw Bad("Nothing at this address on GitHub. Check the link.") }
        if (out.isEmpty()) throw Bad("No logo in this folder.")
        write(c, id, out)
        return out.size
    }
    private fun line(name: String, url: String, dir: String) = "$name\t$url\t$dir"
    private fun write(c: Context, id: String, l: List<String>) {
        val t = File(root(c), "$id.tmp"); t.writeText(l.joinToString("\n"))
        val f = index(c, id); f.delete(); t.renameTo(f)
    }

    suspend fun addLink(c: Context, link: String): LogoPack = withContext(Dispatchers.IO) {
        val g = ghLink(link) ?: throw Bad("Only a GitHub folder works here. For one logo: Edit channel, Change logo.")
        val id = "g" + hex("${g.repo.lowercase()}|${g.ref}|${g.path}")
        val n = readGh(c, id, g)
        val nm = g.repo.substringAfter('/') + if (g.path.isEmpty()) "" else " › " + g.path.substringAfterLast('/')
        withContext(Dispatchers.Main) { put(c, LogoPack(id, false, nm, link.trim(), n)) }
    }

    // ---- Dossier du disque ----
    suspend fun addFolder(c: Context, uri: String, step: (Int) -> Unit): LogoPack = withContext(Dispatchers.IO) {
        val tree = Uri.parse(uri)
        val r = c.contentResolver
        val doc = DocumentsContract.getTreeDocumentId(tree)
        val id = "d" + hex(doc)
        val tmp = File(root(c), "$id.new").apply { deleteRecursively(); mkdirs() }
        val dest = folder(c, id)
        val out = ArrayList<String>()
        try {
            val todo = ArrayDeque<Triple<String, String, Int>>(); todo.add(Triple(doc, "", 0))
            var dirs = 0; var bytes = 0L; var full = false
            while (todo.isNotEmpty() && !full && dirs++ < 500) {
                ensureActive()
                val (d, rel, deep) = todo.removeFirst()
                val kids = ArrayList<Triple<String, String, Long>>()
                try {
                    val cur = r.query(DocumentsContract.buildChildDocumentsUriUsingTree(tree, d), arrayOf(
                        DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                        DocumentsContract.Document.COLUMN_SIZE, DocumentsContract.Document.COLUMN_MIME_TYPE
                    ), null, null, null) ?: throw java.io.IOException()
                    cur.use { q ->
                        while (q.moveToNext()) {
                            val nm = q.getString(1).orEmpty()
                            if (nm.isEmpty() || nm.startsWith(".")) continue
                            if (q.getString(3) == DocumentsContract.Document.MIME_TYPE_DIR) { if (deep < 4) todo.add(Triple(q.getString(0), "$rel$nm/", deep + 1)) }
                            // Un logo pèse peu : les photos et affiches du disque ne sont pas copiées.
                            else if (isLogo(nm) && q.getLong(2) <= 2L * 1024 * 1024) kids.add(Triple(q.getString(0), nm, q.getLong(2)))
                        }
                    }
                } catch (e: Exception) { if (d == doc) throw Bad("The folder can't be read. Is the drive connected?") }
                for ((k, nm, _) in kids) {
                    ensureActive()
                    if (out.size >= 6000 || bytes > 200L * 1024 * 1024) { full = true; break }
                    // Nom stable d'une copie à l'autre : l'adresse gardée pour une chaîne reste la même.
                    val f = File(tmp, hex(rel + nm) + "." + nm.substringAfterLast('.').lowercase())
                    try {
                        r.openInputStream(DocumentsContract.buildDocumentUriUsingTree(tree, k))?.use { i -> f.outputStream().use { o -> bytes += i.copyTo(o) } } ?: continue
                    } catch (e: Exception) { f.delete(); continue }
                    out.add(line(nm.substringBeforeLast('.').replace('\t', ' ').replace('\n', ' '), "file://" + File(dest, f.name).path, rel.replace('\t', ' ').replace('\n', ' ')))
                    if (out.size % 20 == 0) { val n = out.size; withContext(Dispatchers.Main) { step(n) } }
                }
            }
            if (out.isEmpty()) throw Bad("No logo in this folder.")
            dest.deleteRecursively()
            if (!tmp.renameTo(dest)) throw Bad("Not enough space for the logos.")
            write(c, id, out)
        } finally { tmp.deleteRecursively(); seen.clear() }
        val nm = doc.substringAfter(':').trimEnd('/').substringAfterLast('/').ifEmpty { "Drive" }
        withContext(Dispatchers.Main) { put(c, LogoPack(id, true, nm, uri, out.size)) }
    }

    suspend fun again(c: Context, p: LogoPack, step: (Int) -> Unit): LogoPack = if (p.dir) addFolder(c, p.src, step) else addLink(c, p.src)

    // Logo copié qui n'est plus là (réglages restaurés sur une autre TV) : la chaîne garde celui de sa liste.
    private val seen = java.util.concurrent.ConcurrentHashMap<String, Set<String>>()
    fun gone(url: String): Boolean {
        if (!url.startsWith("file://") || "/logopacks/" !in url) return false
        val f = File(url.removePrefix("file://"))
        return f.name !in seen.getOrPut(f.parent.orEmpty()) { f.parentFile?.list()?.toHashSet() ?: emptySet() }
    }

    // ---- Lecture : une ligne par logo, « pk, dossier, nom affiché, nom du fichier, adresse, sous-dossier » ----
    suspend fun lines(c: Context): List<String> = withContext(Dispatchers.IO) {
        load(c)
        val out = ArrayList<String>()
        for (p in list) {
            val f = index(c, p.id)
            if (!p.dir && (!f.exists() || System.currentTimeMillis() - f.lastModified() > WEEK))
                try { ghLink(p.src)?.let { readGh(c, p.id, it) } } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e }
            if (f.exists()) f.forEachLine { if (it.isNotBlank()) out.add("pk\t${p.id}\t${p.name}\t$it") }
        }
        out
    }

    // Ce que l'app a posé elle-même : chaîne -> (logo d'avant, logo posé).
    private fun marks(c: Context): HashMap<Int, Pair<String, String>> {
        val m = HashMap<Int, Pair<String, String>>()
        try { val o = JSONObject(sp(c).getString("m", "{}")); for (k in o.keys()) { val a = o.getJSONArray(k); m[k.toInt()] = a.getString(0) to a.getString(1) } } catch (e: Exception) { }
        return m
    }
    private fun marks(c: Context, m: Map<Int, Pair<String, String>>) {
        val o = JSONObject(); for ((k, v) in m) o.put("$k", JSONArray().put(v.first).put(v.second))
        sp(c).edit().putString("m", o.toString()).apply()
    }

    // Logos à poser sur ces chaînes. Un logo choisi à la main reste : seuls sont remplacés l'absence de choix, un logo posé par ces
    // dossiers, et celui que « Auto logos » aurait donné.
    suspend fun apply(c: Context, all: List<Channel>, g: Cfg, onlyMissing: Boolean): Map<Int, String> = withContext(Dispatchers.IO) {
        val hit = LogoDb.matchPacks(all, g, lines(c))
        if (hit.isEmpty()) return@withContext emptyMap()
        val named = all.filter { it.id in hit && !g.ov[it.id]?.logo.isNullOrBlank() }
        val auto = if (named.isEmpty()) emptyMap() else
            try { LogoDb.match(all, g.copy(ov = g.ov.mapValues { it.value.copy(logo = "") }), LogoDb.builtIn(c, false), false) } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e; emptyMap() }
        val mk = marks(c)
        val out = HashMap<Int, String>()
        for (ch in all) {
            val u = hit[ch.id] ?: continue
            if (onlyMissing && ch.icon.isNotBlank()) continue
            val cur = g.ov[ch.id]?.logo.orEmpty()
            val m = mk[ch.id]?.takeIf { it.second == cur && cur.isNotEmpty() }
            if (cur == u || !(cur.isBlank() || m != null || cur == auto[ch.id] || gone(cur))) continue
            out[ch.id] = u
            mk[ch.id] = (m?.first ?: if (gone(cur)) "" else cur) to u
        }
        if (out.isNotEmpty()) marks(c, mk)
        out
    }

    // Retiré : chaque chaîne reprend le logo qu'elle avait avant.
    suspend fun remove(c: Context, p: LogoPack, ov: Map<Int, Ov>): Map<Int, String> = withContext(Dispatchers.IO) {
        val f = index(c, p.id)
        val urls = if (f.exists()) f.readLines().mapNotNull { it.split('\t').getOrNull(1) }.toHashSet() else hashSetOf()
        val back = "/logopacks/${p.id}/"
        val mk = marks(c); val out = HashMap<Int, String>()
        fun mine(u: String) = u in urls || back in u
        for ((id, m) in mk.toMap()) if (mine(m.second)) { if (ov[id]?.logo == m.second) out[id] = m.first; mk.remove(id) }
        // Copie choisie à la main dans ce dossier : le fichier disparaît, le logo de la liste revient.
        if (p.dir) for ((id, o) in ov) if (id !in out && back in o.logo) out[id] = ""
        marks(c, mk)
        withContext(Dispatchers.Main) { keep(c, list.filter { it.id != p.id }) }
        f.delete(); folder(c, p.id).deleteRecursively(); seen.clear()
        out
    }

    fun allow(c: Context, uri: Uri) { try { c.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (e: Exception) { } }
}
