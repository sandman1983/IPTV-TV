package com.example.iptvtv

import android.content.Context
import java.io.BufferedOutputStream
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.util.zip.Deflater
import java.util.zip.Inflater

// Programmes des chaînes du guide qui ne sont pas dans la playlist : sur le disque, jamais en mémoire.
// Un fichier par guide : des paquets compressés (un par chaîne, à peu près), puis la table chaîne -> paquets.
// Quand un ID EPG est choisi, seuls les paquets de cette chaîne sont lus : pas de nouveau téléchargement.
object GuideStore {
    private const val MAGIC = 0x45475331
    private const val MAX_FILE = 200L * 1024 * 1024       // par guide
    private const val MIN_FREE = 600L * 1024 * 1024       // place toujours laissée à l'appareil
    private const val PENDING = 3 * 1024 * 1024           // en attente d'écriture, tous paquets confondus

    // done : tout le guide a pu être rangé (sinon un ID absent d'ici existe peut-être quand même).
    class Found(val progs: Map<String, List<Prog>>, val done: Boolean)

    private fun dir(ctx: Context) = File(ctx.filesDir, "guides")
    private fun file(d: File, url: String): File =
        File(d, java.security.MessageDigest.getInstance("SHA-1").digest(url.toByteArray()).joinToString("") { "%02x".format(it.toInt() and 0xFF) } + ".gs")

    fun writer(ctx: Context, url: String): Writer? = writerIn(dir(ctx), url)
    fun writerIn(d: File, url: String): Writer? = try { d.mkdirs(); Writer(d, file(d, url)) } catch (e: Exception) { null }

    // Fichiers des guides retirés, et écritures interrompues.
    fun clean(ctx: Context, urls: Collection<String>) {
        val d = dir(ctx)
        val ok = urls.map { file(d, it).name }.toHashSet()
        val now = System.currentTimeMillis()
        d.listFiles()?.forEach { if (it.name !in ok && now - it.lastModified() > (if (it.name.endsWith(".tmp")) 6 * 3600_000L else 3 * 86400_000L)) it.delete() }
    }

    fun read(ctx: Context, url: String, ids: Set<String>): Found? = readIn(dir(ctx), url, ids)
    fun readIn(d: File, url: String, ids: Set<String>): Found? {
        val f = file(d, url)
        if (!f.exists()) return null
        return try {
            RandomAccessFile(f, "r").use { r ->
                val len = r.length()
                if (len < 17) return null
                r.seek(len - 13)
                val at = r.readLong(); val done = r.readBoolean()
                if (r.readInt() != MAGIC || at < 0 || at > len - 13) return null
                val t = ByteArray((len - 13 - at).toInt()); r.seek(at); r.readFully(t)
                val i = DataInputStream(ByteArrayInputStream(t))
                val parts = HashMap<String, ArrayList<LongArray>>()
                repeat(i.readInt()) {
                    val id = i.readUTF(); val n = i.readInt()
                    val l = if (id in ids) ArrayList<LongArray>() else null
                    repeat(n) { val x = longArrayOf(i.readLong(), i.readInt().toLong(), i.readInt().toLong()); l?.add(x) }
                    if (l != null) parts[id] = l
                }
                val from = System.currentTimeMillis() - 3 * 3600000L
                val out = HashMap<String, List<Prog>>()
                for ((id, l) in parts) {
                    val ps = ArrayList<Prog>()
                    for (x in l) {
                        val z = ByteArray(x[1].toInt()); r.seek(x[0]); r.readFully(z)
                        val b = ByteArray(x[2].toInt())
                        val inf = Inflater(true)
                        try { inf.setInput(z); var k = 0; while (k < b.size) { val g = inf.inflate(b, k, b.size - k); if (g <= 0) break; k += g } } finally { inf.end() }
                        val s = DataInputStream(ByteArrayInputStream(b))
                        while (s.available() > 0) {
                            val st = s.readLong(); val sp = s.readLong()
                            val p = mkProg(s.readUTF(), s.readUTF(), s.readUTF(), s.readUTF(), s.readUTF(), st, sp)
                            if (sp <= st || sp > from) ps.add(p)
                        }
                    }
                    ps.sortBy { it.start }
                    if (ps.isNotEmpty()) out[id] = ps
                }
                Found(dedupEpg(Epg(out)).progs, done)
            }
        } catch (e: Exception) { null }
    }

    // ID des chaînes rangées ici (elles ont des programmes) ; null : pas de fichier, ou guide pas rangé en entier.
    fun idsOf(ctx: Context, url: String): Set<String>? {
        val f = file(dir(ctx), url)
        if (!f.exists()) return null
        return try {
            RandomAccessFile(f, "r").use { r ->
                val len = r.length()
                if (len < 17) return null
                r.seek(len - 13)
                val at = r.readLong(); val done = r.readBoolean()
                if (r.readInt() != MAGIC || !done || at < 0 || at > len - 13) return null
                val t = ByteArray((len - 13 - at).toInt()); r.seek(at); r.readFully(t)
                val i = DataInputStream(ByteArrayInputStream(t))
                val out = HashSet<String>()
                repeat(i.readInt()) { out.add(i.readUTF()); i.skipBytes(i.readInt() * 16) }
                out
            }
        } catch (e: Exception) { null }
    }

    class Writer(private val d: File, private val f: File) {
        private val tmp = File(d, f.name + "." + System.nanoTime() + ".tmp")
        private val o = BufferedOutputStream(FileOutputStream(tmp), 65536)
        private var pos = 0L
        private var bad = false         // disque plein ou en panne : le guide se charge quand même, sans ce rangement
        private var full = false
        private var waiting = 0
        private val bufs = HashMap<String, ByteArrayOutputStream>()
        private val table = HashMap<String, ArrayList<LongArray>>()
        private val def = Deflater(Deflater.BEST_SPEED, true)
        private var z = ByteArray(65536)

        fun add(ch: String, st: Long, sp: Long, title: String, sub: String, desc: String, cat: String, icon: String) {
            if (bad || full || ch.isEmpty() || ch.length > 500) return
            try {
                val b = bufs.getOrPut(ch) { ByteArrayOutputStream(1024) }
                val n0 = b.size()
                val s = DataOutputStream(b)
                s.writeLong(st); s.writeLong(sp)
                s.writeUTF(title.take(1000)); s.writeUTF(sub.take(2000)); s.writeUTF(desc.take(4000)); s.writeUTF(cat.take(500))
                s.writeUTF(if (icon.length > 3000) "" else icon)
                waiting += b.size() - n0
                if (waiting >= PENDING) flush()
            } catch (e: Exception) { bad = true }
        }

        private fun flush() {
            if (pos > MAX_FILE || d.usableSpace < MIN_FREE) full = true
            else for ((ch, b) in bufs) {
                val x = b.toByteArray()
                def.reset(); def.setInput(x); def.finish()
                var n = 0
                while (!def.finished()) {
                    if (n == z.size) z = z.copyOf(z.size * 2)
                    n += def.deflate(z, n, z.size - n)
                }
                o.write(z, 0, n)
                table.getOrPut(ch) { ArrayList(1) }.add(longArrayOf(pos, n.toLong(), x.size.toLong()))
                pos += n
            }
            bufs.clear(); waiting = 0
        }

        // cut : guide lu en partie ; un fichier complet déjà là est gardé.
        fun done(cut: Boolean) {
            try {
                if (!bad) flush()
                if (bad || (cut && f.exists())) { drop(); return }
                val t = ByteArrayOutputStream()
                val s = DataOutputStream(t)
                s.writeInt(table.size)
                for ((ch, l) in table) { s.writeUTF(ch); s.writeInt(l.size); for (x in l) { s.writeLong(x[0]); s.writeInt(x[1].toInt()); s.writeInt(x[2].toInt()) } }
                s.writeLong(pos); s.writeBoolean(!full && !cut); s.writeInt(MAGIC)
                t.writeTo(o); o.close(); def.end()
                if (!tmp.renameTo(f)) tmp.delete()
            } catch (e: Exception) { bad = true; drop() }
        }

        fun drop() {
            bufs.clear()
            try { o.close() } catch (e: Exception) { }
            try { def.end() } catch (e: Exception) { }
            tmp.delete()
        }
    }
}
