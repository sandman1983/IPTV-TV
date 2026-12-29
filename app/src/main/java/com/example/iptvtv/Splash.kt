package com.example.iptvtv

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.first

// Écran de démarrage : affiché une seule fois par lancement (le drapeau est remis à zéro quand on quitte l'app).
object SplashState {
    @Volatile var done = false
    // Passe à true quand les chaînes et le guide sont chargés (renseigné par l'écran principal).
    var ready by androidx.compose.runtime.mutableStateOf(false)
    // Ouverture à l'écran : la chaîne de l'accueil reste muette, pour ne pas se mélanger aux sons de l'ouverture.
    var cover by androidx.compose.runtime.mutableStateOf(false)
}

private val SP_BG = Color(0xFF06070B)
private val SP_GOLD: Color get() = if (Th.tinted || Th.atelier) Th.sel else Palette.own(Th.mode) ?: Color(0xFFD4AF6A)   // le logo suit le thème

// Ouverture « Lumière » : une ligne de lumière traverse l'écran et s'ouvre en anneau, le losange se met en place, le « play »
// s'allume, les lettres se rassemblent, puis le logo s'envole en grains d'or et l'accueil apparaît derrière.
// Elle est dessinée par son propre fil, sur sa propre surface : l'accueil qui se charge pendant ce temps ne la fait pas saccader.
@Composable
fun SplashScreen(maxWaitMs: Int = 30000, onDone: () -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val view = remember { SplashView(ctx) }
    val snd = remember { SplashSound(ctx.applicationContext) }
    // Fond noir tant que la surface n'est pas prête ; retiré juste avant la sortie (l'accueil se voit alors à travers la surface).
    var back by remember { androidx.compose.runtime.mutableStateOf(true) }
    val finished = remember { booleanArrayOf(false) }
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { view.quit(); if (!finished[0]) snd.stop() } }
    LaunchedEffect(Unit) {
        SplashState.cover = true
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { snd.prepare() }
        kotlinx.coroutines.withTimeoutOrNull(1500L) { while (!view.alive) kotlinx.coroutines.delay(16) }
        // Le son commence par 0,4 s de silence ; l'image démarre pile à la fin de ce silence.
        snd.playIntro()
        val t0 = System.nanoTime() + 400_000_000L
        view.startAt = t0
        kotlinx.coroutines.withTimeoutOrNull(maxWaitMs.toLong()) {
            androidx.compose.runtime.snapshotFlow { SplashState.ready }.first { it }
        }
        // Un court instant pour que les images de l'accueil s'affichent, et jamais avant la fin de l'intro (4 s).
        val left = 3_950L - (System.nanoTime() - t0) / 1_000_000L
        kotlinx.coroutines.delay(maxOf(left, 700L))
        back = false
        kotlinx.coroutines.delay(60)
        snd.playExit()
        view.exitAt = System.nanoTime() + 200_000_000L
        kotlinx.coroutines.delay(200L + SplashView.EXIT_MS + 60L)
        finished[0] = true
        SplashState.cover = false
        onDone()
    }
    Box(Modifier.fillMaxSize().then(if (back) Modifier.background(SP_BG) else Modifier)) {
        androidx.compose.ui.viewinterop.AndroidView(factory = { view }, modifier = Modifier.fillMaxSize())
    }
}

// Tout est dessiné dans un repère de 1920 x 1080, agrandi ou réduit à la taille de l'écran. t en secondes.
private class SplashView(ctx: android.content.Context) : android.view.SurfaceView(ctx), android.view.SurfaceHolder.Callback {
    companion object { const val EXIT_MS = 900L }

    // Heures (nanoTime) du début de l'intro et de la sortie ; 0 = pas encore.
    @Volatile var startAt = 0L
    @Volatile var exitAt = 0L
    // La surface existe et le fil dessine.
    @Volatile var alive = false
    @Volatile private var run = false
    private var worker: Thread? = null

    init {
        setZOrderOnTop(true)
        holder.setFormat(android.graphics.PixelFormat.TRANSLUCENT)
        holder.addCallback(this)
        isFocusable = false
    }

    override fun surfaceCreated(h: android.view.SurfaceHolder) {
        run = true
        worker = Thread({ loop(h) }, "splash").apply { priority = Thread.MAX_PRIORITY; start() }
    }
    override fun surfaceChanged(h: android.view.SurfaceHolder, f: Int, w: Int, hh: Int) { }
    override fun surfaceDestroyed(h: android.view.SurfaceHolder) { quit() }
    fun quit() {
        run = false
        val w = worker; worker = null
        try { w?.join(300) } catch (e: Exception) { }
    }

    private fun loop(h: android.view.SurfaceHolder) {
        while (run) {
            var c: android.graphics.Canvas? = null
            try {
                c = if (android.os.Build.VERSION.SDK_INT >= 26) h.lockHardwareCanvas() else h.lockCanvas()
                if (c != null) draw(c, System.nanoTime())
            } catch (e: Throwable) {
            } finally {
                if (c != null) try { h.unlockCanvasAndPost(c); alive = true } catch (e: Throwable) { }
            }
            if (c == null) try { Thread.sleep(8) } catch (e: Exception) { }
        }
    }

    // ----- Outils -----
    // Couleur choisie dans les réglages : le logo et sa lumière la prennent aussi.
    private val own = Palette.own(Th.mode)
    private val gold = own?.let { android.graphics.Color.rgb((it.red * 255).toInt(), (it.green * 255).toInt(), (it.blue * 255).toInt()) } ?: if (Th.tinted) 0xFFC6FF1A.toInt() else if (Th.atelier) 0xFFF9F2E2.toInt() else 0xFFE6BE62.toInt()
    private val cx = 960f
    private val cy = 446f
    private val rr = 214f
    private fun sg(t: Float, a: Float, d: Float) = ((t - a) / d).coerceIn(0f, 1f)
    private fun out(x: Float): Float { val y = 1f - x.coerceIn(0f, 1f); return 1f - y * y * y }
    private fun io(v: Float): Float { val x = v.coerceIn(0f, 1f); val y = 2f - 2f * x; return if (x < 0.5f) 4f * x * x * x else 1f - y * y * y / 2f }
    private fun bounce(x: Float): Float { val y = x.coerceIn(0f, 1f) - 1f; return 1f + 2.70158f * y * y * y + 1.70158f * y * y }
    private fun mix(a: Float, b: Float, k: Float) = a + (b - a) * k
    private fun a255(a: Float) = (a.coerceIn(0f, 1f) * 255f).toInt()

    private val fill = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
    private val line = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { style = android.graphics.Paint.Style.STROKE }
    private val text = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        typeface = android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.BOLD); textSize = 94f
    }
    private val add = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.ADD)
    // Lueur ronde de rayon 1, placée et agrandie au dessin (rien n'est recréé à chaque image).
    private fun g(a: Float, r: Int, gr: Int, b: Int) =
        if (own != null && r > b + 20) { val m = maxOf(r, gr, b); android.graphics.Color.argb(a255(a), (m * own.red).toInt(), (m * own.green).toInt(), (m * own.blue).toInt()) }
        // Neon : la même ouverture, en citron vert.
        else if (Th.tinted && r > b + 20) android.graphics.Color.argb(a255(a), (r * 0.78f).toInt(), minOf(255f, gr * 1.12f).toInt(), (b * 0.3f).toInt())
        // Caravage : en lumière blanche, à peine chaude.
        else if (Th.atelier && r > b + 20) { val m = maxOf(r, gr, b); android.graphics.Color.argb(a255(a), m, (m * 0.96f).toInt(), (m * 0.87f).toInt()) }
        else android.graphics.Color.argb(a255(a), r, gr, b)
    private val glow = android.graphics.Paint().apply {
        isDither = true
        shader = android.graphics.RadialGradient(
            0f, 0f, 1f,
            intArrayOf(g(1f, 255, 214, 140), g(0.62f, 255, 214, 140), g(0.27f, 255, 214, 140), g(0.08f, 255, 214, 140), g(0.015f, 255, 214, 140), g(0f, 255, 214, 140)),
            floatArrayOf(0f, 0.12f, 0.3f, 0.55f, 0.8f, 1f), android.graphics.Shader.TileMode.CLAMP
        )
    }
    private fun ray(r: Int, gr: Int, b: Int) = android.graphics.Paint().apply {
        xfermode = add
        shader = android.graphics.LinearGradient(
            -1f, 0f, 1f, 0f, intArrayOf(g(0f, 255, 200, 110), g(1f, r, gr, b), g(0f, 255, 200, 110)), floatArrayOf(0f, 0.5f, 1f),
            android.graphics.Shader.TileMode.CLAMP
        )
    }
    private val raySoft = ray(255, 206, 130)
    private val rayCore = ray(255, 244, 218)
    private val shine = android.graphics.Paint().apply {
        xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.SRC_ATOP)
        shader = android.graphics.LinearGradient(
            -90f, 0f, 90f, 60f, intArrayOf(0x00FFFFFF, 0xB3FFFFFF.toInt(), 0x00FFFFFF), floatArrayOf(0f, 0.5f, 1f), android.graphics.Shader.TileMode.CLAMP
        )
    }
    private val tri = android.graphics.Path().apply { moveTo(-18f, -42f); lineTo(42f, 0f); lineTo(-18f, 42f); close() }
    // Grains d'or posés sur l'anneau, le losange et le « play » ; ils s'envolent à l'ouverture de l'accueil.
    // Pour chaque grain : x, y, élan, taille, teinte, direction.
    private val grains: Array<FloatArray> = java.util.Random(41L).let { rn ->
        Array(620) { i ->
            var x: Float
            var y: Float
            if (i < 330) {
                val a = i / 330f * 6.283f
                x = rr * kotlin.math.cos(a); y = rr * kotlin.math.sin(a)
            } else if (i < 500) {
                val q = (i - 330) / 170f * 4f
                val n = q.toInt()
                val f = q - n
                val px = floatArrayOf(0f, 88f, 0f, -88f, 0f)
                val py = floatArrayOf(-88f, 0f, 88f, 0f, -88f)
                x = mix(px[n], px[n + 1], f); y = mix(py[n], py[n + 1], f)
            } else {
                var u = rn.nextFloat()
                var v = rn.nextFloat()
                if (u + v > 1f) { u = 1f - u; v = 1f - v }
                x = -18f + 60f * u; y = -42f + 42f * u + 84f * v
            }
            floatArrayOf(x, y, 260f + rn.nextFloat() * 900f, 0.8f + rn.nextFloat() * 1.9f, rn.nextFloat(), rn.nextFloat() * 6.283f)
        }
    }
    private val dot = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { xfermode = add }
    private fun dust(c: android.graphics.Canvas, t: Float, ex: Float) {
        val q = out(ex)
        // Ils s'allument sur le logo, puis s'éteignent en s'éloignant.
        val al = (ex * 12f).coerceAtMost(1f) * (1f - ex) * 0.95f
        if (al <= 0f) return
        for (p in grains) {
            val x = cx + p[0] + kotlin.math.cos(p[5]) * q * (260f + p[2] * 0.7f)
            val y = cy + p[1] + kotlin.math.sin(p[5]) * q * (200f + p[2] * 0.5f)
            val a = al * (0.65f + 0.35f * kotlin.math.sin(t * 9f + p[5]))
            val gr = 206 + (40f * p[4]).toInt()
            val bl = 130 + (70f * p[4]).toInt()
            if (p[4] > 0.8f) {
                dot.color = g(a * 0.13f, 255, 214, 140)
                c.drawCircle(x, y, p[3] * 5f, dot)
            }
            dot.color = g(a, 255, gr, bl)
            c.drawCircle(x, y, p[3] * 1.15f, dot)
        }
    }
    private val oval = android.graphics.RectF()
    private val letters = listOf("E", "L", "I", "T", "E", "", "TV")

    private fun halo(c: android.graphics.Canvas, x: Float, y: Float, r: Float, a: Float) {
        if (a <= 0f || r < 1f) return
        glow.alpha = a255(a)
        c.save(); c.translate(x, y); c.scale(r, r); c.drawCircle(0f, 0f, 1f, glow); c.restore()
    }
    private fun streak(c: android.graphics.Canvas, half: Float, a: Float, th: Float) {
        if (a <= 0f || half < 1f) return
        fun one(p: android.graphics.Paint, h: Float, k: Float) {
            p.alpha = a255(a * k)
            c.save(); c.translate(cx, cy); c.scale(half, h * th); c.drawRect(-1f, -1f, 1f, 1f, p); c.restore()
        }
        one(raySoft, 16f, 0.10f); one(raySoft, 6f, 0.28f); one(rayCore, 1.6f, 1f)
    }
    // Petite lumière qui tourne sur l'anneau (elle continue tant que l'accueil n'est pas prêt).
    private fun comet(c: android.graphics.Canvas, t: Float, a: Float) {
        if (a <= 0f) return
        val h = -1.57f + t * 2.6f
        oval.set(cx - rr, cy - rr, cx + rr, cy + rr)
        line.xfermode = add
        for (i in 0 until 46) {
            val u = 1f - i / 46f
            line.color = g(a * 0.75f * u * u, 255, 226, 165)
            line.strokeWidth = 1.5f + 4f * u
            c.drawArc(oval, Math.toDegrees((h - (i + 1) * 0.03f).toDouble()).toFloat(), 1.95f, false, line)
        }
        line.xfermode = null
        val x = cx + rr * kotlin.math.cos(h); val y = cy + rr * kotlin.math.sin(h)
        halo(c, x, y, 46f, 0.8f * a)
    }
    private fun word(c: android.graphics.Canvas, t: Float) {
        val near = 94f * (0.24f + 0.55f * (1f - out(sg(t, 2.05f, 1f))))
        var tot = -near
        for (l in letters) tot += if (l.isEmpty()) 30f else text.measureText(l) + near
        var x = cx - tot / 2f
        for ((i, l) in letters.withIndex()) {
            if (l.isEmpty()) {
                x += 30f
            } else {
                text.color = if (l == "TV") gold else 0xFFF5F2EA.toInt()
                text.alpha = a255(out(sg(t, 2.05f + kotlin.math.abs(i - 3) * 0.06f, 0.7f)))
                c.drawText(l, x, cy + 368f, text)
                x += text.measureText(l) + near
            }
        }
    }

    private fun draw(c: android.graphics.Canvas, now: Long) {
        val t = if (startAt == 0L) 0f else ((now - startAt) / 1e9f).coerceAtLeast(0f)
        val ex = if (exitAt == 0L) 0f else ((now - exitAt) / (EXIT_MS * 1e6f)).coerceIn(0f, 1f)
        if (ex >= 1f) { c.drawColor(0, android.graphics.PorterDuff.Mode.CLEAR); return }
        // Sortie : le noir s'efface et laisse voir l'accueil.
        c.drawColor(android.graphics.Color.argb(a255(1f - io(ex * 1.35f)), 3, 3, 4), android.graphics.PorterDuff.Mode.SRC)
        val w = c.width.toFloat(); val s = w / 1920f
        c.save(); c.translate(0f, (c.height - 1080f * s) / 2f); c.scale(s, s)
        // Le logo et les lettres s'effacent ensemble, plus vite que le noir.
        val stay = 1f - (ex * 2.2f).coerceAtMost(1f)
        if (stay > 0f) {
        if (ex > 0f) c.saveLayerAlpha(320f, -180f, 1600f, 1080f, a255(stay)) else c.save()
        // 1) La ligne de lumière, puis l'anneau.
        val on = sg(t, 0.3f, 0.12f); val wide = out(sg(t, 0.3f, 0.5f)); val m = io(sg(t, 0.85f, 0.65f))
        halo(c, cx, cy, 620f, (0.10f + 0.05f * kotlin.math.sin(t * 2.2f)) * m)
        if (on > 0f && m < 1f) {
            halo(c, cx, cy, 60f + 300f * on * (1f - m), 0.9f * on * (1f - m * 0.9f))
            streak(c, mix(20f, 1050f, wide) * mix(1f, 0.24f, m), on * (1f - m * m * m), mix(1.6f, 1f, wide))
        }
        // Reflet : il ne touche que le logo et les lettres, dessinés à part pendant son passage.
        val sh = sg(t, 3f, 0.85f)
        val layer = sh > 0f && sh < 1f && ex == 0f
        val id = if (layer) c.saveLayer(400f, cy - rr - 20f, 1520f, cy + 440f, null) else -1
        if (m > 0f) {
            val rx = mix(900f, rr, m); val ry = (rr * bounce(m)).coerceAtLeast(0.1f)
            line.color = gold; line.alpha = a255(mix(0.2f, 0.72f, m)); line.strokeWidth = mix(1.2f, 3.2f, m)
            oval.set(cx - rx, cy - ry, cx + rx, cy + ry)
            c.drawOval(oval, line)
        }
        // 2) Losange et « play ».
        val d = bounce(sg(t, 1.35f, 0.6f)); val p = bounce(sg(t, 1.8f, 0.42f))
        if (d > 0.01f) {
            val side = 124f * (0.2f + 0.8f * d)
            line.color = gold; line.strokeWidth = 6.5f
            c.save(); c.translate(cx, cy); c.rotate(-135f + 180f * d)
            c.drawRoundRect(-side / 2f, -side / 2f, side / 2f, side / 2f, 17f, 17f, line); c.restore()
        }
        if (p > 0.01f) {
            fill.color = gold
            c.save(); c.translate(cx, cy); c.scale(p, p); c.drawPath(tri, fill); c.restore()
        }
        // 3) Lettres.
        word(c, t)
        if (layer) {
            c.save(); c.translate(560f + 800f * io(sh), 0f); c.drawRect(-400f, cy - rr - 20f, 400f, cy + 440f, shine); c.restore()
            c.restoreToCount(id)
        }
        // 4) Éclats : onde, éclair doux, trait sur le « play ».
        val o = sg(t, 1.5f, 0.9f)
        if (o > 0f && o < 1f) {
            line.color = g(0.45f * (1f - o) * (1f - o), 255, 222, 150); line.strokeWidth = 2.5f
            c.drawCircle(cx, cy, rr + 560f * out(o), line)
        }
        val fl = sg(t, 1.42f, 0.7f)
        if (fl > 0f && fl < 1f) halo(c, cx, cy, 460f, 0.5f * (1f - fl) * (1f - fl) * (fl * 12f).coerceAtMost(1f))
        comet(c, t - 1.5f, sg(t, 1.5f, 0.2f) * (1f - (ex * 5f).coerceAtMost(1f)))
        val pf = sg(t, 1.95f, 0.6f)
        if (pf > 0f && pf < 1f) streak(c, 560f * out(pf * 2f), 0.75f * (1f - pf) * (1f - pf), 0.8f)
        c.restore()
        }
        // Chargement long : un mot discret en bas.
        val wait = sg(t, 6.5f, 0.8f) * (1f - (ex * 5f).coerceAtMost(1f))
        if (wait > 0f) {
            val old = text.textSize
            text.textSize = 30f; text.color = 0xFF8E8A80.toInt(); text.alpha = a255(wait)
            val msg = tr("Getting everything ready\u2026")
            c.drawText(msg, 960f - text.measureText(msg) / 2f, 960f, text)
            text.textSize = old
        }
        // 5) Les grains d'or.
        if (ex > 0f) dust(c, t, ex)
        c.restore()
    }
}

// Petit logo (anneau + losange + "play") utilisé dans l'en-tête de l'accueil.
@Composable
fun EliteLogo(modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val c = Offset(size.width / 2f, size.height / 2f)
        val r = size.minDimension / 2f - 1.5.dp.toPx()
        drawCircle(SP_GOLD, radius = r, center = c, style = Stroke(1.6.dp.toPx()))
        val side = r * 0.58f
        rotate(45f, pivot = c) {
            drawRoundRect(
                SP_GOLD, topLeft = Offset(c.x - side / 2, c.y - side / 2), size = Size(side, side),
                cornerRadius = CornerRadius(side * 0.16f), style = Stroke(1.8.dp.toPx())
            )
        }
        val t = r * 0.2f
        val tri = Path().apply {
            moveTo(c.x - t * 0.45f, c.y - t * 1.05f)
            lineTo(c.x + t * 1.05f, c.y)
            lineTo(c.x - t * 0.45f, c.y + t * 1.05f)
            close()
        }
        drawPath(tri, SP_GOLD)
    }
}
