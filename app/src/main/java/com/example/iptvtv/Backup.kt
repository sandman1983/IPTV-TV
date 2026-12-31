package com.example.iptvtv

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.DocumentsContract
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

// Une sauvegarde gardée : son nom, son adresse, son heure.
class BkFile(val name: String, val uri: String, val time: Long) {
    val undo get() = name.startsWith(AutoBackup.UNDO)
}

// Sauvegarde automatique : la même chose que « Back up everything », faite toute seule en quittant l'app,
// dans un dossier à côté des enregistrements (clé USB). Un fichier par jour, les 7 derniers jours gardés.
object AutoBackup {
    private const val DIR = "Elite TV backups"
    private const val PRE = "elite-tv-"
    const val UNDO = "before-restore-"
    private const val KEEP = 7
    private const val DAY = 86400000L
    private const val NO_DISK = "The drive was not found"
    // Ce qui bouge tout seul ne compte pas comme un changement.
    private val QUIET = listOf("autobk", "recnews", "scores", "scores_c", "oneline")

    private val df get() = SimpleDateFormat("yyyy-MM-dd-HHmm", Locale.US)
    private fun sp(c: Context) = c.getSharedPreferences("autobk", 0)

    fun on(c: Context): Boolean = sp(c).getBoolean("on", true)
    fun setOn(c: Context, v: Boolean) { sp(c).edit().putBoolean("on", v).putLong("since", System.currentTimeMillis()).apply() }

    @Volatile var busy = false; private set
    @Volatile private var closed = false      // restauration en cours : plus rien n'est écrit

    // ----- Le dossier : sur la clé des enregistrements, ou dans l'app si aucune n'est choisie -----
    private class Place(val c: Context, dvr: String) {
        private val tree: Uri? = if (dvr.isBlank()) null else Uri.parse(dvr)
        private val local = File(c.getExternalFilesDir(null) ?: c.filesDir, DIR)
        private var dir: Uri? = null

        private fun kids(doc: String): List<Pair<String, String>> {
            val out = ArrayList<Pair<String, String>>()
            c.contentResolver.query(
                DocumentsContract.buildChildDocumentsUriUsingTree(tree!!, doc),
                arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null
            )?.use { q -> while (q.moveToNext()) out.add(Pair(q.getString(0), q.getString(1).orEmpty())) } ?: throw java.io.IOException(NO_DISK)
            return out
        }
        // Ouvre le dossier (créé seulement pour écrire). Faux : il n'existe pas encore.
        fun open(create: Boolean): Boolean {
            val t = tree
            if (t == null) return if (create) { local.mkdirs(); true } else local.isDirectory
            val root = DocumentsContract.getTreeDocumentId(t)
            val d = kids(root).firstOrNull { it.second == DIR }?.first
            dir = if (d != null) DocumentsContract.buildDocumentUriUsingTree(t, d)
                else if (create) DocumentsContract.createDocument(c.contentResolver, DocumentsContract.buildDocumentUriUsingTree(t, root), DocumentsContract.Document.MIME_TYPE_DIR, DIR)
                else null
            return dir != null
        }
        fun all(): List<Pair<String, String>> {
            val t = tree ?: return local.listFiles().orEmpty().map { Pair(it.name, Uri.fromFile(it).toString()) }
            return kids(DocumentsContract.getDocumentId(dir!!)).map { Pair(it.second, DocumentsContract.buildDocumentUriUsingTree(t, it.first).toString()) }
        }
        // Écrit sous un nom provisoire, puis renommé : une coupure ne laisse jamais une sauvegarde à moitié écrite dans la liste.
        fun write(name: String, text: String) {
            val b = text.toByteArray()
            if (tree == null) {
                val p = File(local, "$name.part")
                p.writeBytes(b)
                if (!p.renameTo(File(local, name))) throw java.io.IOException("Cannot write the backup")
                return
            }
            val r = c.contentResolver
            val u = DocumentsContract.createDocument(r, dir!!, "application/octet-stream", "$name.part") ?: throw java.io.IOException("Cannot write the backup")
            (r.openOutputStream(u) ?: throw java.io.IOException("Cannot write the backup")).use { it.write(b) }
            DocumentsContract.renameDocument(r, u, name)
        }
        fun drop(uri: String) {
            try { val u = Uri.parse(uri); if (u.scheme == "file") File(u.path ?: "").delete() else DocumentsContract.deleteDocument(c.contentResolver, u) } catch (e: Exception) { }
        }
    }

    private fun parse(l: List<Pair<String, String>>): List<BkFile> = l.mapNotNull { (n, u) ->
        if (!n.endsWith(".json")) return@mapNotNull null
        val d = when { n.startsWith(PRE) -> n.substring(PRE.length); n.startsWith(UNDO) -> n.substring(UNDO.length); else -> return@mapNotNull null }
        val t = try { df.parse(d.removeSuffix(".json"))?.time } catch (e: Exception) { null } ?: return@mapNotNull null
        BkFile(n, u, t)
    }.sortedByDescending { it.time }

    // Ce qu'on peut effacer : plusieurs du même jour (la plus récente reste) et au-delà des 7 derniers jours ; un seul « avant restauration ».
    fun extra(l: List<BkFile>): List<BkFile> {
        val day = SimpleDateFormat("yyyyMMdd", Locale.US)
        val days = l.filter { !it.undo }.sortedByDescending { it.time }.groupBy { day.format(Date(it.time)) }.values.toList()
        return days.flatMap { it.drop(1) } + days.drop(KEEP).map { it.first() } + l.filter { it.undo }.sortedByDescending { it.time }.drop(1)
    }

    // Le contenu, ou null si les données gardées ne sont pas lisibles : jamais une bonne sauvegarde remplacée par une vide.
    private fun content(c: Context): String? {
        val s = loadSources(c)
        if (s.isEmpty()) return null
        val raw = c.getSharedPreferences("cfg", 0).getString("j", null)
        if (raw != null) cfgFromJson(JSONObject(raw))
        val p = exportPrefs(c)
        p.remove("autobk")
        return exportConfig(s, loadCfg(c), p)
    }
    private fun print(text: String): String {
        val j = JSONObject(text)
        j.optJSONObject("prefs")?.let { p -> QUIET.forEach { p.remove(it) } }
        return java.security.MessageDigest.getInstance("SHA-256").digest(j.toString().toByteArray()).joinToString("") { "%02x".format(it) }
    }

    // On quitte l'app : sauvegarde s'il y a du nouveau. En arrière-plan, rien n'attend.
    @Synchronized
    fun run(ctx: Context) {
        val c = ctx.applicationContext
        if (busy || closed || !on(c)) return
        busy = true
        Thread {
            try {
                Thread.sleep(300)       // les derniers réglages finissent de s'écrire
                val now = System.currentTimeMillis()
                val text = content(c)
                if (text != null) {
                    val h = print(text)
                    if (h != sp(c).getString("hash", "") || now - sp(c).getLong("last", 0L) > 6 * DAY) {
                        val p = Place(c, loadCfg(c).dvrUri)
                        p.open(true)
                        val name = PRE + df.format(Date(now)) + ".json"
                        if (p.all().none { it.first == name }) p.write(name, text)
                        sp(c).edit().putString("hash", h).putLong("last", now).putString("err", "").commit()
                        val l = p.all()
                        l.filter { it.first.endsWith(".part") }.forEach { p.drop(it.second) }
                        extra(parse(l)).forEach { p.drop(it.uri) }
                    }
                }
            } catch (e: Throwable) {
                sp(c).edit().putString("err", why(e)).commit()
            }
            busy = false
        }.start()
    }
    fun why(e: Throwable): String =
        if (e is java.io.FileNotFoundException || e is SecurityException || e is IllegalArgumentException || e.message == NO_DISK) NO_DISK
        else if (e.message.orEmpty().contains("ENOSPC")) "The drive is full" else "The backup could not be written"

    // Exit : l'app s'arrête quand la sauvegarde est finie (5 s au plus).
    fun thenStop(n: Int = 0) {
        Handler(Looper.getMainLooper()).postDelayed({
            // Rouverte entre-temps : elle reste ouverte.
            if (n > 0 && RecService.seen) return@postDelayed
            if (busy && n < 20) thenStop(n + 1) else android.os.Process.killProcess(android.os.Process.myPid())
        }, if (n == 0) 400L else 250L)
    }

    // ----- Réglages -----
    fun label(t: Long): String {
        val a = Calendar.getInstance(); val b = Calendar.getInstance().also { it.timeInMillis = t }
        fun same() = a.get(Calendar.YEAR) == b.get(Calendar.YEAR) && a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR)
        if (same()) return "Today " + hm(t)
        a.add(Calendar.DAY_OF_YEAR, -1)
        if (same()) return "Yesterday " + hm(t)
        return SimpleDateFormat("EEE d MMM", Lang.loc).format(Date(t)) + " " + hm(t)
    }
    fun status(c: Context, dvr: String): String {
        if (!on(c)) return "Off"
        val last = sp(c).getLong("last", 0L)
        val err = sp(c).getString("err", "").orEmpty()
        val where = if (dvr.isBlank()) "on this device · choose a drive in Recording" else "on your drive"
        return (if (err.isNotEmpty()) "$err last time · " else "") + (if (last > 0L) "Last: " + label(last) + " · " + where else "Made when you leave the app, " + where)
    }
    // Pour la ligne « Backup and restore » de Setup.
    fun short(c: Context): String {
        val last = sp(c).getLong("last", 0L)
        return if (!on(c)) "Automatic backup is off" else if (sp(c).getString("err", "").orEmpty().isNotEmpty()) sp(c).getString("err", "") + " last time"
            else if (last > 0L) "Last: " + label(last) else "Made when you leave the app"
    }
    // La liste, la plus récente d'abord. (hors du fil principal ; exception : clé absente)
    fun list(c: Context): List<BkFile> {
        val p = Place(c, loadCfg(c).dvrUri)
        return try { if (!p.open(false)) emptyList() else parse(p.all()) } catch (e: Exception) { throw java.io.IOException(why(e)) }
    }

    // 7 jours sans sauvegarde : un seul message, puis au plus un par semaine.
    fun warning(c: Context): String? {
        if (!on(c)) return null
        val s = sp(c); val now = System.currentTimeMillis()
        if (s.getLong("since", 0L) == 0L) { s.edit().putLong("since", now).apply(); return null }
        val err = s.getString("err", "").orEmpty()
        if (err.isEmpty() || now - maxOf(s.getLong("last", 0L), s.getLong("since", 0L), s.getLong("told", 0L)) < 7 * DAY) return null
        s.edit().putLong("told", now).apply()
        return "No backup for 7 days: ${err.replaceFirstChar { it.lowercase() }}"
    }

    // Les réglages d'aujourd'hui gardés avant un grand changement (restauration, liste de chaînes). (hors du fil principal)
    fun keepNow(ctx: Context) {
        val c = ctx.applicationContext
        val p = Place(c, loadCfg(c).dvrUri)
        p.open(true)
        val name = UNDO + df.format(Date()) + ".json"
        val mine = content(c) ?: throw java.io.IOException("Your current settings could not be saved first. Nothing was changed.")
        if (p.all().none { it.first == name }) p.write(name, mine)
    }

    // Lecture d'une sauvegarde, état actuel gardé d'abord. Renvoie de quoi finir (fil principal), ou lève une erreur en clair. (hors du fil principal)
    fun prepare(ctx: Context, f: BkFile): () -> Unit {
        val c = ctx.applicationContext
        val text = c.contentResolver.openInputStream(Uri.parse(f.uri))?.bufferedReader()?.use { it.readText() } ?: throw java.io.IOException("This backup can't be read.")
        val r = importConfig(text) ?: throw java.io.IOException("This backup can't be read.")
        if (r.first.isEmpty()) throw java.io.IOException("This backup has no source in it.")
        val prefs = JSONObject(text).optJSONObject("prefs")
        val dvr = loadCfg(c).dvrUri
        keepNow(c)
        // La liste des enregistrements reste celle d'aujourd'hui : ceux faits depuis ne disparaissent pas.
        prefs?.let { x -> listOf("rec", "recnews", "oneline", "autobk").forEach { x.remove(it) } }
        return {
            // D'un trait sur le fil principal, puis redémarrage : l'écran ouvert ne peut pas réécrire ses anciens réglages par-dessus.
            closed = true
            if (prefs != null) importPrefs(c, prefs)
            saveSources(c, r.first)
            c.getSharedPreferences("src", 0).edit().commit()
            // Dossier des enregistrements : celui d'aujourd'hui (l'app en a l'autorisation).
            c.getSharedPreferences("cfg", 0).edit().putString("j", cfgToJson(r.second.copy(dvrUri = dvr)).toString()).commit()
            try { c.startActivity(android.content.Intent.makeRestartActivityTask(android.content.ComponentName(c, MainActivity::class.java))) } catch (e: Exception) { }
            Runtime.getRuntime().exit(0)
        }
    }
}
