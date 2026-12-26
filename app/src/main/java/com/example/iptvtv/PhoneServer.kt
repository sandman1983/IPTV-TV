package com.example.iptvtv

import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.util.concurrent.Executors

// Petite page web servie par la TV, sur le réseau de la maison seulement, le temps que le QR code est à l'écran :
// on tape l'abonnement sur le téléphone, la TV le vérifie et répond sur le téléphone.
// L'adresse contient un mot au hasard : sans le QR code (ou l'adresse affichée), la page n'existe pas.
class PhoneLogin(val m3u: Boolean, val host: String, val user: String, val pass: String, val url: String, val insecure: Boolean)

class PhoneServer(
    private val ip: String,
    private val t: (String) -> String,                       // traduction
    private val check: (PhoneLogin) -> String,               // "" = accepté, sinon le message (en anglais) ; "cert|…" : propose de continuer quand même
    private val done: (PhoneLogin) -> Unit
) {
    private val word = java.security.SecureRandom().let { r -> (1..6).map { "abcdefghjkmnpqrstuvwxyz23456789"[r.nextInt(31)] }.joinToString("") }
    private val srv = ServerSocket(0, 8, InetAddress.getByName(ip))
    private val pool = Executors.newFixedThreadPool(6)
    @Volatile private var over = false                       // abonnement reçu : la page ne prend plus rien
    val address = "http://$ip:${srv.localPort}/$word"

    fun start() {
        Thread {
            while (!srv.isClosed) {
                val s = try { srv.accept() } catch (e: Exception) { break }
                try { pool.execute { serve(s) } } catch (e: Exception) { try { s.close() } catch (x: Exception) { } }
            }
        }.apply { isDaemon = true }.start()
    }
    fun stop() { try { srv.close() } catch (e: Exception) { }; pool.shutdown() }

    private fun line(i: InputStream): String? {
        val b = ByteArrayOutputStream()
        while (true) {
            val c = i.read()
            if (c < 0) return if (b.size() == 0) null else b.toString("ISO-8859-1")
            if (c == '\n'.code) return b.toString("ISO-8859-1").trimEnd('\r')
            if (b.size() > 8000) return null
            b.write(c)
        }
    }

    private fun serve(s: Socket) {
        var got: PhoneLogin? = null
        try {
            s.use {
                s.soTimeout = 10000
                val i = s.getInputStream().buffered()
                val req = line(i)?.split(' ') ?: return
                if (req.size < 2) return
                var len = 0
                for (k in 0 until 60) {
                    val h = line(i) ?: return
                    if (h.isEmpty()) break
                    if (h.startsWith("content-length:", true)) len = h.substringAfter(':').trim().toIntOrNull() ?: 0
                }
                if (req[1].substringBefore('?').trimEnd('/') != "/$word") { reply(s, 404, page("<p>${esc(t("Scan the code on the TV again."))}</p>")); return }
                if (req[0] != "POST") { reply(s, 200, if (over) finished() else form(emptyMap(), "")); return }
                if (len !in 1..8000) { reply(s, 200, form(emptyMap(), "")); return }
                val b = ByteArray(len); var n = 0
                while (n < len) { val r = i.read(b, n, len - n); if (r < 0) return; n += r }
                val f = String(b, Charsets.UTF_8).split('&').mapNotNull { p ->
                    try { URLDecoder.decode(p.substringBefore('='), "UTF-8") to URLDecoder.decode(p.substringAfter('=', ""), "UTF-8").trim() } catch (e: Exception) { null }
                }.toMap()
                fun g(k: String) = f[k].orEmpty()
                val l = PhoneLogin(g("kind") == "m3u", g("host"), g("user"), g("pass"), g("url"), g("anyway") == "1")
                // Un envoi à la fois (double appui sur « Connect »).
                val err = synchronized(this) {
                    if (over) ""
                    else if (l.m3u && l.url.isEmpty()) "Enter the link first."
                    else if (!l.m3u && l.host.isEmpty()) "Enter the server address."
                    else if (!l.m3u && (l.user.isEmpty() || l.pass.isEmpty())) "Enter the username and the password."
                    else check(l).also { if (it.isEmpty()) { over = true; got = l } }
                }
                reply(s, 200, if (err.isEmpty()) finished() else form(f, err))
            }
        } catch (e: Exception) { }
        // Après la réponse : le téléphone a déjà son message quand la TV change d'écran.
        got?.let { done(it) }
    }

    private fun reply(s: Socket, code: Int, html: String) {
        val b = html.toByteArray(Charsets.UTF_8)
        val o = s.getOutputStream()
        o.write(("HTTP/1.1 $code ${if (code == 200) "OK" else "Not Found"}\r\nContent-Type: text/html; charset=utf-8\r\nContent-Length: ${b.size}\r\n" +
            "Cache-Control: no-store\r\nReferrer-Policy: no-referrer\r\nConnection: close\r\n\r\n").toByteArray())
        o.write(b); o.flush()
    }

    private fun esc(x: String) = x.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;").replace("'", "&#39;")
    private fun page(body: String) = """<!DOCTYPE html><html><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><title>Elite TV</title><style>
body{margin:0;background:#0b0c10;color:#f2f2f2;font:16px/1.45 system-ui,sans-serif}main{max-width:420px;margin:0 auto;padding:24px 20px}
h1{font-size:22px;margin:0 0 4px}h2{font-size:17px;margin:26px 0 8px}p{color:#b8bcc6;margin:0 0 12px}label{display:block;margin:12px 0 4px;color:#b8bcc6;font-size:14px}
input{width:100%;box-sizing:border-box;padding:13px;border-radius:10px;border:1px solid #3a3e4a;background:#171920;color:#fff;font-size:16px}
button{width:100%;margin-top:16px;padding:14px;border:0;border-radius:10px;background:#f2f2f2;color:#111;font-size:16px;font-weight:700}
.e{border:1px solid #ffb4a9;color:#ffd9d3;border-radius:10px;padding:12px;margin:14px 0 0}</style></head><body><main><h1>Elite TV</h1>$body</main></body></html>"""
    private fun finished() = page("<h2>✓ ${esc(t("Done! Look at the TV."))}</h2>")
    private fun form(f: Map<String, String>, err0: String): String {
        val cert = err0.startsWith("cert|"); val err = err0.removePrefix("cert|")
        val m3u = f["kind"] == "m3u"
        fun inp(k: String, lab: String, mode: String, ph: String = "") =
            "<label for=\"$k\">${esc(t(lab))}</label><input id=\"$k\" name=\"$k\" value=\"${esc(f[k].orEmpty())}\" inputmode=\"$mode\" placeholder=\"${esc(ph)}\" autocapitalize=\"off\" autocorrect=\"off\" autocomplete=\"off\" spellcheck=\"false\">"
        val e = if (err.isEmpty()) "" else "<div class=\"e\">${esc(t(err))}</div>"
        val go = "<form method=\"post\" onsubmit=\"var b=this.querySelector('button');b.textContent='${esc(t("Checking…")).replace("\\", "")}'\">"
        return page("<p>${esc(t("Type the login here, the TV does the rest."))}</p>" +
            go + "<input type=\"hidden\" name=\"kind\" value=\"xtream\"><h2>${esc(t("Username and password"))}</h2>" +
            inp("host", "Server address", "url", "http://…") + inp("user", "Username", "text") + inp("pass", "Password", "text") + (if (m3u) "" else e) +
            (if (cert) "<input type=\"hidden\" name=\"anyway\" value=\"1\">" else "") +
            "<button>${esc(t(if (cert) "Connect anyway (less secure)" else "Connect"))}</button></form>" +
            go + "<input type=\"hidden\" name=\"kind\" value=\"m3u\"><h2>${esc(t("Or a playlist link"))}</h2>" +
            inp("url", "Playlist address (URL)", "url", "http://…") + (if (m3u) e else "") + "<button>${esc(t("Connect"))}</button></form>")
    }
}
