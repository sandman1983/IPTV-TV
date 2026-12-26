package com.example.iptvtv

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.ContentProvider
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.database.Cursor
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.media.tv.TvContract
import android.net.Uri
import android.os.Build
import android.os.ParcelFileDescriptor
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject

// Rangée « Recent channels » sur l'écran d'accueil de la Shield : les dernières chaînes regardées, avec la vignette du
// programme en cours et le picon, comme les cartes de l'accueil de l'app.
// L'app garde un petit fichier (chaînes récentes + leurs programmes des 48 h à venir, sans aucune adresse de flux) ;
// une tâche de fond le relit pour changer les cartes à la fin de chaque programme, même quand l'app est fermée.
object ShieldRow {
    const val ACTION = "com.example.iptvtv.CHANNEL"
    const val AUTH = "com.example.iptvtv.rowpics"
    private const val KEY = "recent_channels"
    private const val MAX = 8
    private const val W = 640
    private const val H = 360
    private val CHANNELS: Uri = Uri.parse("content://android.media.tv/channel")
    private val PROGRAMS: Uri = Uri.parse("content://android.media.tv/preview_program")
    private val lock = Mutex()

    // Chaîne demandée depuis l'accueil de la Shield, pas encore lancée (null = rien) ; son nom, montré en attendant.
    var open by mutableStateOf<Int?>(null)
    var openName by mutableStateOf("")

    // L'app est ouverte par une carte de la rangée.
    fun take(i: Intent?): Boolean {
        if (i == null || i.action != ACTION || !i.hasExtra("ch")) return false
        if ((i.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) != 0) return false
        openName = i.getStringExtra("nm").orEmpty()
        open = i.getIntExtra("ch", 0)
        return true
    }

    private fun file(c: Context) = File(c.filesDir, "shield_row.json")
    fun dir(c: Context) = File(c.filesDir, "rowpics")

    // Appelé par l'app quand les chaînes récentes ou le guide changent.
    suspend fun save(c: Context, list: List<Channel>, epg: Epg) {
        if (Build.VERSION.SDK_INT < 26) return
        try {
            val now = System.currentTimeMillis()
            val arr = JSONArray()
            for (ch in list.take(MAX)) {
                val pr = JSONArray()
                for (p in epg.progs[ch.epgId].orEmpty()) {
                    if (p.stop <= now) continue
                    if (p.start > now + 48 * 3600_000L) break
                    pr.put(JSONObject().put("t", p.title).put("i", p.icon).put("c", p.cat).put("s", p.start).put("e", p.stop))
                }
                arr.put(JSONObject().put("id", ch.id).put("n", niceName(ch.name)).put("l", ch.icon).put("v", ch.invert).put("p", pr))
            }
            file(c).writeText(arr.toString())
            // Première fois : la rangée est créée pendant que l'app est ouverte (le système l'affiche alors tout seul).
            if (channelId(c) < 0L) publish(c)
        } catch (e: Exception) { }
    }

    // Une chaîne et son programme en cours.
    private class Card(val id: Int, val name: String, val logo: String, val inv: Boolean, val title: String, val pic: String, val cat: String, val stop: Long)

    // Met la rangée à jour. Rend le nombre de millisecondes avant la prochaine mise à jour utile.
    suspend fun publish(c: Context): Long = lock.withLock {
        val hour = 3600_000L
        if (Build.VERSION.SDK_INT < 26) return@withLock hour
        var wait = hour
        try {
            if (!file(c).exists()) return@withLock hour
            val now = System.currentTimeMillis()
            val cards = ArrayList<Card>()
            val arr = JSONArray(file(c).readText())
            for (k in 0 until arr.length()) {
                val o = arr.getJSONObject(k)
                val pr = o.getJSONArray("p")
                var cur: JSONObject? = null
                for (j in 0 until pr.length()) {
                    val p = pr.getJSONObject(j)
                    val s = p.getLong("s"); val e = p.getLong("e")
                    if (s <= now && now < e) { cur = p; wait = minOf(wait, e - now); break }
                    if (s > now) { wait = minOf(wait, s - now); break }
                }
                cards.add(
                    Card(
                        o.getInt("id"), o.getString("n"), o.optString("l"), o.optBoolean("v"),
                        cur?.optString("t").orEmpty(), cur?.optString("i").orEmpty(), cur?.optString("c").orEmpty(), cur?.getLong("e") ?: 0L
                    )
                )
            }
            val chId = channelId(c).let { if (it >= 0L) it else create(c) }
            if (chId < 0L) return@withLock hour
            setupImages(c)
            // Cartes déjà dans la rangée : mises à jour sur place (la sélection de la Shield ne saute pas).
            val old = HashMap<String, Long>()
            val extra = ArrayList<Long>()
            c.contentResolver.query(PROGRAMS, arrayOf("_id", "channel_id", "internal_provider_id"), null, null, null)?.use { q ->
                while (q.moveToNext()) {
                    if (q.getLong(1) != chId) continue
                    val key = q.getString(2).orEmpty()
                    if (key.isEmpty() || old.containsKey(key)) extra.add(q.getLong(0)) else old[key] = q.getLong(0)
                }
            }
            val used = HashSet<String>()
            cards.forEachIndexed { k, card ->
                val pic = picture(c, card)
                if (pic != null) used.add(pic)
                val open = Intent(ACTION).setComponent(ComponentName(c, MainActivity::class.java))
                    .putExtra("ch", card.id).putExtra("nm", card.name)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                val v = ContentValues().apply {
                    put("channel_id", chId)
                    put("type", 6)                          // une chaîne
                    put("poster_art_aspect_ratio", 0)       // 16:9
                    put("title", card.title.ifBlank { card.name })
                    put("short_description", if (card.title.isBlank()) "" else card.name + " · " + tr("until " + SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(card.stop))))
                    put("internal_provider_id", card.id.toString())
                    put("intent_uri", open.toUri(Intent.URI_INTENT_SCHEME))
                    put("weight", 1000 - k)                 // la dernière chaîne regardée d'abord
                    if (pic != null) put("poster_art_uri", "content://$AUTH/$pic")
                }
                val id = old.remove(card.id.toString())
                if (id == null) c.contentResolver.insert(PROGRAMS, v)
                else c.contentResolver.update(ContentUris.withAppendedId(PROGRAMS, id), v, null, null)
            }
            for (id in extra + old.values) c.contentResolver.delete(ContentUris.withAppendedId(PROGRAMS, id), null, null)
            // Anciennes images : gardées 10 minutes (la Shield est peut-être en train de les lire), puis effacées.
            dir(c).listFiles()?.forEach { f -> if (f.name !in used && now - f.lastModified() > 600_000L) f.delete() }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Throwable) { }
        (wait + 15_000L).coerceIn(60_000L, hour)
    }

    // Notre rangée dans la liste du système, ou -1.
    private fun channelId(c: Context): Long {
        c.contentResolver.query(CHANNELS, arrayOf("_id", "type", "internal_provider_id"), null, null, null)?.use { q ->
            while (q.moveToNext()) if (q.getString(1) == "TYPE_PREVIEW" && q.getString(2) == KEY) return q.getLong(0)
        }
        return -1L
    }

    private fun create(c: Context): Long {
        if (Build.VERSION.SDK_INT < 26) return -1L
        val home = Intent(Intent.ACTION_MAIN).setComponent(ComponentName(c, MainActivity::class.java)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val v = ContentValues().apply {
            put("type", "TYPE_PREVIEW")
            put("display_name", tr("Recent channels"))
            put("internal_provider_id", KEY)
            put("app_link_intent_uri", home.toUri(Intent.URI_INTENT_SCHEME))
        }
        val id = c.contentResolver.insert(CHANNELS, v)?.let { ContentUris.parseId(it) } ?: return -1L
        try {
            val d = c.getDrawable(R.drawable.ic_launcher)
            if (d != null) {
                val b = Bitmap.createBitmap(192, 192, Bitmap.Config.ARGB_8888)
                d.setBounds(0, 0, 192, 192); d.draw(Canvas(b))
                c.contentResolver.openOutputStream(TvContract.buildChannelLogoUri(id))?.use { o -> b.compress(Bitmap.CompressFormat.PNG, 100, o) }
            }
        } catch (e: Exception) { }
        try { TvContract.requestChannelBrowsable(c, id) } catch (e: Exception) { }
        return id
    }

    // Image d'une carte : vignette (ou fond aux couleurs du logo) + ombre du coin + picon en bas à gauche, mêmes proportions
    // que la carte de l'accueil. Rend le nom du fichier ; un fichier déjà prêt est réutilisé.
    private suspend fun picture(c: Context, k: Card): String? {
        val base = "p" + Integer.toHexString("${k.pic}|${k.logo}|${k.inv}|${if (k.pic.isBlank()) k.cat + k.title else ""}".hashCode()) + "_" + Integer.toHexString(k.id)
        val f = File(dir(c), "$base.jpg")
        if (f.exists() && f.length() > 0L) { f.setLastModified(System.currentTimeMillis()); return f.name }
        return try {
            dir(c).mkdirs()
            val out = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888)
            val cv = Canvas(out)
            val soft = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
            val all = RectF(0f, 0f, W.toFloat(), H.toFloat())
            val pic = if (k.pic.isBlank()) null else bitmap(c, coil.request.ImageRequest.Builder(c).data(k.pic).size(W, H).precision(coil.size.Precision.INEXACT))
            if (pic != null) {
                val wide = pic.width.toFloat() / pic.height >= 1.45f
                if (wide) cv.drawBitmap(pic, null, fit(pic, true), soft)
                else {
                    // Affiche carrée ou verticale : entière au centre, sur un fond flou d'elle-même.
                    val tiny = Bitmap.createScaledBitmap(pic, 24, (24f * pic.height / pic.width).toInt().coerceIn(1, 64), true)
                    cv.drawBitmap(tiny, null, fit(tiny, true), soft)
                    cv.drawColor(0x59000000)
                    cv.drawBitmap(pic, null, fit(pic, false), soft)
                }
            } else cv.drawBitmap(artBitmap(c, k.logo, k.cat, k.title, W, H), null, all, soft)
            var logoOk = k.logo.isBlank()
            if (k.logo.isNotBlank()) {
                // Carte de l'accueil : 166 x 93 dp, picon dans 36 x 20 dp à 5 dp du coin.
                val u = W / 166f
                val lw = (36f * u).toInt(); val lh = (20f * u).toInt()
                val shade = Paint().apply {
                    shader = RadialGradient(
                        0f, H.toFloat(), H * 0.95f,
                        intArrayOf(0x73000000, 0x4D000000, 0x1F000000, 0x08000000, 0), floatArrayOf(0f, 0.3f, 0.6f, 0.85f, 1f), Shader.TileMode.CLAMP
                    )
                }
                cv.drawRect(all, shade)
                val lg = bitmap(c, coil.request.ImageRequest.Builder(c).data(k.logo).size(480, 480).precision(coil.size.Precision.INEXACT).transformations(EvenLogoFit(lw, lh, 0f, 1f)))
                if (lg != null) {
                    logoOk = true
                    if (k.inv) soft.colorFilter = android.graphics.ColorMatrixColorFilter(floatArrayOf(-1f, 0f, 0f, 0f, 255f, 0f, -1f, 0f, 0f, 255f, 0f, 0f, -1f, 0f, 255f, 0f, 0f, 0f, 1f, 0f))
                    cv.drawBitmap(lg, 5f * u, H - 5f * u - lg.height, soft)
                }
            }
            // Vignette ou picon pas reçu (pas de réseau) : autre nom, pour réessayer à la prochaine mise à jour.
            val g = if (logoOk && (k.pic.isBlank() || pic != null)) f else File(dir(c), base + "_" + java.lang.Long.toHexString(System.currentTimeMillis()) + ".jpg")
            val tmp = File(dir(c), base + ".tmp")
            tmp.outputStream().use { o -> out.compress(Bitmap.CompressFormat.JPEG, 90, o) }
            if (tmp.renameTo(g)) g.name else null
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Throwable) { null }
    }

    // Place de l'image dans la carte : remplit (coupe ce qui dépasse) ou entière.
    private fun fit(b: Bitmap, fill: Boolean): RectF {
        val sx = W.toFloat() / b.width; val sy = H.toFloat() / b.height
        val s = if (fill) maxOf(sx, sy) else minOf(sx, sy)
        val w = b.width * s; val h = b.height * s
        return RectF((W - w) / 2f, (H - h) / 2f, (W + w) / 2f, (H + h) / 2f)
    }

    private suspend fun bitmap(c: Context, r: coil.request.ImageRequest.Builder): Bitmap? {
        val d = (coil.Coil.imageLoader(c).execute(r.allowHardware(false).build()) as? coil.request.SuccessResult)?.drawable ?: return null
        (d as? android.graphics.drawable.BitmapDrawable)?.bitmap?.let { return it }
        val w = d.intrinsicWidth.coerceIn(1, W); val h = d.intrinsicHeight.coerceIn(1, H)
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        d.setBounds(0, 0, w, h); d.draw(Canvas(b))
        return b
    }

    // ----- Tâche de fond -----
    // 1 = tout de suite (on quitte l'app) ; 2 et 3 = à la fin du programme en cours, à tour de rôle
    // (une tâche ne peut pas se reprogrammer elle-même pendant qu'elle tourne).
    private const val SOON = 7401
    private const val NEXT_A = 7402
    private const val NEXT_B = 7403

    fun soon(c: Context) { if (file(c).exists()) plan(c, SOON, 900L, 4_000L) }

    fun next(c: Context, running: Int, wait: Long) {
        val id = if (running == NEXT_A) NEXT_B else NEXT_A
        try {
            val js = c.getSystemService(Context.JOB_SCHEDULER_SERVICE) as JobScheduler
            if (running == SOON) js.cancel(NEXT_B)
        } catch (e: Exception) { }
        plan(c, id, wait, wait + 120_000L)
    }

    private fun plan(c: Context, id: Int, from: Long, to: Long) {
        if (Build.VERSION.SDK_INT < 26) return
        try {
            val js = c.getSystemService(Context.JOB_SCHEDULER_SERVICE) as JobScheduler
            js.schedule(
                JobInfo.Builder(id, ComponentName(c, ShieldRowJob::class.java))
                    .setMinimumLatency(from).setOverrideDeadline(to).setPersisted(true).build()
            )
        } catch (e: Exception) { }
    }
}

class ShieldRowJob : JobService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var work: Job? = null

    override fun onStartJob(p: JobParameters): Boolean {
        val app = applicationContext
        work = scope.launch {
            val wait = ShieldRow.publish(app)
            jobFinished(p, false)
            ShieldRow.next(app, p.jobId, wait)
        }
        return true
    }

    // Arrêtée par le système : on recommencera plus tard.
    override fun onStopJob(p: JobParameters): Boolean { work?.cancel(); return true }
}

// Donne à l'accueil de la Shield les images des cartes, et rien d'autre (lecture seule).
class RowPics : ContentProvider() {
    override fun onCreate(): Boolean = true
    override fun getType(uri: Uri): String = "image/jpeg"
    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor? {
        val n = uri.lastPathSegment.orEmpty()
        val c = context
        if (c == null || mode != "r" || !Regex("p[0-9a-f_]+\\.jpg").matches(n)) throw java.io.FileNotFoundException()
        return ParcelFileDescriptor.open(File(ShieldRow.dir(c), n), ParcelFileDescriptor.MODE_READ_ONLY)
    }
    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0
}
