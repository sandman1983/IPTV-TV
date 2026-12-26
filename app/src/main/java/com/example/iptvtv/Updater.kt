package com.example.iptvtv

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

// Mise à jour depuis l'app : la dernière version publiée est comparée à celle-ci, téléchargée, vérifiée,
// puis confiée à l'installateur d'Android (qui demande toujours l'accord, et refuse une app signée par une autre clé).
// Numéro de version = minutes depuis 1970 au moment de la compilation : il augmente toujours, et donne la date.
object Updater {
    private const val API = "https://api.github.com/repos/sandman1983/IPTV-TV/releases/tags/latest"
    private const val APK = "https://github.com/sandman1983/IPTV-TV/releases/download/latest/Elite-TV.apk"

    var state by mutableStateOf(""); private set      // "", check, ok (à jour), new, load, err
    var msg by mutableStateOf(""); private set
    var pct by mutableStateOf(0); private set
    var code by mutableStateOf(0); private set        // version proposée
    var card by mutableStateOf(false)
    private var size = 0L
    private var sha = ""
    private var last = 0L

    @Suppress("DEPRECATION")
    fun mine(c: Context): Int = try { c.packageManager.getPackageInfo(c.packageName, 0).versionCode } catch (e: Exception) { Int.MAX_VALUE }
    private fun file(c: Context) = File(File(c.cacheDir, "update").apply { mkdirs() }, "Elite-TV.apk")
    fun label(): String =
        SimpleDateFormat("d MMM yyyy, HH:mm", Locale.ENGLISH).apply { timeZone = TimeZone.getTimeZone("UTC") }.format(Date(code * 60000L)) +
            " UTC" + if (size > 0) " · %.1f MB".format(Locale.ENGLISH, size / 1048576f) else ""

    private fun open(u: String): HttpURLConnection = (URL(u).openConnection() as HttpURLConnection).apply {
        connectTimeout = 15000; readTimeout = 20000
        setRequestProperty("User-Agent", "EliteTV")
        useCaches = false
    }

    // Y a-t-il une version plus récente ? (quiet : au démarrage, sans rien dire si Internet ne répond pas)
    suspend fun check(c: Context, quiet: Boolean = false) {
        if (state == "check" || state == "load") return
        if (state == "new" && System.currentTimeMillis() - last < 60_000L) return
        val before = state
        state = "check"
        try {
            val j = withContext(Dispatchers.IO) {
                val h = open(API)
                try {
                    if (h.responseCode != 200) throw java.io.IOException("HTTP ${h.responseCode}")
                    org.json.JSONObject(h.inputStream.bufferedReader().use { it.readText() })
                } finally { h.disconnect() }
            }
            last = System.currentTimeMillis()
            val n = Regex("code (\\d+)").find(j.optString("body"))?.groupValues?.get(1)?.toIntOrNull() ?: 0
            val a = j.optJSONArray("assets")?.let { l -> (0 until l.length()).map { l.getJSONObject(it) } }?.firstOrNull { it.optString("name") == "Elite-TV.apk" }
            if (a != null && n > mine(c)) {
                code = n; size = a.optLong("size"); sha = a.optString("digest").removePrefix("sha256:").takeIf { it.length == 64 }.orEmpty()
                state = "new"
            } else {
                state = "ok"
                withContext(Dispatchers.IO) { file(c).delete() }     // mise à jour déjà installée : le fichier ne sert plus
            }
        } catch (e: Exception) {
            if (e is CancellationException) { state = before; throw e }
            if (quiet) state = before else { state = "err"; msg = "Can't check right now. Try again in a moment." }
        }
    }

    // Une fois par jour au plus, à l'ouverture de l'app : une petite carte sur l'accueil.
    suspend fun daily(c: Context) {
        val p = c.getSharedPreferences("upd", 0)
        if (System.currentTimeMillis() - p.getLong("t", 0L) in 0 until 20 * 3600_000L) return
        check(c, quiet = true)
        if (state != "new" && state != "ok") return
        p.edit().putLong("t", System.currentTimeMillis()).apply()
        if (state == "new") card = true
    }

    private fun sum(f: File): String {
        val d = java.security.MessageDigest.getInstance("SHA-256")
        f.inputStream().use { i -> val b = ByteArray(65536); while (true) { val n = i.read(b); if (n < 0) break; d.update(b, 0, n) } }
        return d.digest().joinToString("") { "%02x".format(it.toInt() and 0xFF) }
    }
    // Fichier complet, bien Elite TV, et plus récent que l'app.
    @Suppress("DEPRECATION")
    private fun good(c: Context, f: File): Boolean {
        if (!f.exists() || (size > 0 && f.length() != size)) return false
        if (sha.isNotEmpty() && sum(f) != sha) return false
        val i = c.packageManager.getPackageArchiveInfo(f.path, 0) ?: return false
        return i.packageName == c.packageName && i.versionCode > mine(c)
    }

    suspend fun install(c: Context) {
        if (state == "check" || state == "load") return
        // Installer ferme l'app : un enregistrement en cours serait coupé.
        if (Dvr.active()) { state = "new"; msg = "Recording now: update when it is finished."; return }
        msg = ""; pct = 0; state = "load"
        try {
            val f = file(c)
            val ok = withContext(Dispatchers.IO) {
                if (good(c, f)) return@withContext true      // déjà téléchargée (installation annulée juste avant)
                val tmp = File(f.path + ".tmp")
                val h = open(APK)
                try {
                    if (h.responseCode != 200) throw java.io.IOException("HTTP ${h.responseCode}")
                    val total = if (size > 0) size else h.contentLength.toLong()
                    h.inputStream.use { i -> tmp.outputStream().use { o ->
                        val b = ByteArray(65536); var got = 0L
                        while (true) {
                            ensureActive()
                            val n = i.read(b); if (n < 0) break
                            o.write(b, 0, n); got += n
                            if (total > 0) { val q = (got * 100 / total).toInt().coerceIn(0, 100); withContext(Dispatchers.Main) { pct = q } }
                        }
                    } }
                } finally { h.disconnect() }
                f.delete(); tmp.renameTo(f)
                good(c, f).also { if (!it) f.delete() }
            }
            // Une version encore plus récente a pu être publiée entre-temps : on revérifie au prochain appui.
            if (!ok) { state = "err"; msg = "The download is not complete. Try again."; return }
            state = "new"
            if (Dvr.active()) { msg = "Recording now: update when it is finished."; return }
            val uri = androidx.core.content.FileProvider.getUriForFile(c, c.packageName + ".update", f)
            Lock.away = true        // l'installateur passe devant : ce n'est pas « quitter l'app »
            // CLEAR_TASK : l'installateur de la mise à jour précédente peut être resté ouvert derrière ; sans ça, Android le ramène
            // devant au lieu d'en ouvrir un nouveau, il se ferme aussitôt, et il fallait un deuxième OK.
            fun box() = c.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
            box()
            // Elite TV encore (ou de nouveau) devant juste après : la fenêtre ne s'est pas ouverte, une seule nouvelle demande.
            kotlinx.coroutines.delay(1500)
            val me = activityOf(c) as? androidx.lifecycle.LifecycleOwner
            if (me?.lifecycle?.currentState == androidx.lifecycle.Lifecycle.State.RESUMED) { Lock.away = true; box() }
        } catch (e: Exception) {
            if (e is CancellationException) { state = "new"; throw e }
            Lock.away = false
            state = "err"; msg = "Download failed. Try again."
        }
    }
}

// La même petite carte que les nouvelles des enregistrements : sans bouton, elle s'en va toute seule.
@Composable
fun UpdateCard(modifier: Modifier) {
    DarkZone()
    Column(modifier.width(300.dp).clip(RoundedCornerShape(12.dp)).background(Th.guideBg).border(1.dp, Th.selLine, RoundedCornerShape(12.dp)).padding(16.dp)) {
        Text(tr("New version available"), color = Th.sel, fontSize = 14.sp, fontWeight = FontWeight.Bold)
        Text(tr("To install it: Settings > About"), color = Th.text, fontSize = 14.sp, modifier = Modifier.padding(top = 2.dp))
    }
}
