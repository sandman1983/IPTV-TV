package com.example.iptvtv

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// Image quand un programme n'a pas de vignette.
// Avec le logo de la chaîne : fond aux couleurs du logo (dégradé vers une teinte plus sombre) + un symbole discret
// selon le genre (terrain pour le sport, micro pour l'info…). Logo blanc / noir / gris : couleur du genre, sinon or sombre.
// Sans aucune info : le fond d'origine (lueur + anneaux aux couleurs du thème).
@Composable
@Suppress("UNUSED_PARAMETER")
fun ArtBg(glyph: Boolean = false, modifier: Modifier = Modifier.fillMaxSize(), logo: String = "", cat: String = "", title: String = "") {
    val a = Th.sel
    val theme = artTheme(cat, title)
    if (logo.isBlank() && theme == ArtTheme.NONE) {
        Box(
            modifier
                .background(Brush.verticalGradient(listOf(Color(0xFF0C0F16), Color(0xFF1B2232))))
                .drawBehind {
                    val g = Offset(size.width * 0.92f, size.height * 0.12f)
                    drawCircle(Brush.radialGradient(listOf(a.copy(alpha = 0.34f), Color.Transparent), center = g, radius = size.width * 0.6f), radius = size.width * 0.6f, center = g)
                    val c = Offset(size.width * 0.96f, size.height * 1.02f)
                    for (i in 1..3) drawCircle(a.copy(alpha = 0.40f - i * 0.08f), radius = size.height * (0.30f + i * 0.17f), center = c, style = Stroke(1.5f))
                }
        )
        return
    }
    val ctx = LocalContext.current
    val logoCol by produceState(LogoColor.cached(logo), logo) { if (logo.isNotBlank() && value == null) value = LogoColor.get(ctx, logo) }
    val base = logoCol?.takeIf { it != Color.Unspecified } ?: theme.col ?: (if (Th.sapphire) Color(0xFF2B4C82) else Color(0xFF7A5A1E))
    Box(
        modifier
            .background(Brush.linearGradient(listOf(shade(base, 0.62f), shade(base, 0.30f), shade(base, 0.14f)), start = Offset.Zero, end = Offset.Infinite))
            .drawBehind {
                // Lueur de la couleur en haut à droite : de la profondeur plutôt qu'un aplat.
                val g = Offset(size.width * 0.86f, size.height * 0.08f)
                drawCircle(Brush.radialGradient(listOf(lighten(base).copy(alpha = 0.38f), Color.Transparent), center = g, radius = size.width * 0.62f), radius = size.width * 0.62f, center = g)
                drawSymbol(theme, Color.White.copy(alpha = 0.13f))
            }
    )
}

// Le même fond, en image (rangée de l'accueil de la Shield).
suspend fun artBitmap(ctx: android.content.Context, logo: String, cat: String, title: String, w: Int, h: Int): android.graphics.Bitmap {
    val theme = artTheme(cat, title)
    val logoCol = if (logo.isBlank()) null else LogoColor.get(ctx, logo)
    val base = logoCol?.takeIf { it != Color.Unspecified } ?: theme.col ?: (if (Th.sapphire) Color(0xFF2B4C82) else Color(0xFF7A5A1E))
    val b = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888)
    val cv = androidx.compose.ui.graphics.Canvas(android.graphics.Canvas(b))
    androidx.compose.ui.graphics.drawscope.CanvasDrawScope().draw(
        androidx.compose.ui.unit.Density(1f), androidx.compose.ui.unit.LayoutDirection.Ltr, cv, Size(w.toFloat(), h.toFloat())
    ) {
        drawRect(Brush.linearGradient(listOf(shade(base, 0.62f), shade(base, 0.30f), shade(base, 0.14f)), start = Offset.Zero, end = Offset.Infinite))
        val g = Offset(size.width * 0.86f, size.height * 0.08f)
        drawCircle(Brush.radialGradient(listOf(lighten(base).copy(alpha = 0.38f), Color.Transparent), center = g, radius = size.width * 0.62f), radius = size.width * 0.62f, center = g)
        drawSymbol(theme, Color.White.copy(alpha = 0.13f))
    }
    return b
}

private fun shade(c: Color, k: Float) = Color(c.red * k, c.green * k, c.blue * k, 1f)
private fun lighten(c: Color) = Color(c.red + (1f - c.red) * 0.25f, c.green + (1f - c.green) * 0.25f, c.blue + (1f - c.blue) * 0.25f, 1f)

enum class ArtTheme(val col: Color?) {
    SPORT(Color(0xFF1F7A52)), NEWS(Color(0xFF2456A0)), KIDS(Color(0xFFD9822B)), MUSIC(Color(0xFF7B4BC4)),
    MOVIE(Color(0xFF9E2B3A)), DOC(Color(0xFF1E8A8A)), NONE(null)
}

private val RX_SPORT = Regex("sport|football|foot\\b|soccer|f[uú]tbol|liga|league|ligue|champions|match|partit|partido|jornada|tennis|nba|basket|rugby|formula|\\bf1\\b|moto ?gp|boxe|boxing|cycl|golf|handball|\\bvs\\.?\\b| v ")
private val RX_NEWS = Regex("news|info|journal|actualit|noticias|telediario|\\bjt\\b|d[ée]bat|politi|m[ée]t[ée]o|weather")
private val RX_KIDS = Regex("kids|enfant|jeunesse|infantil|cartoon|dessin anim|anime|animation|junior")
private val RX_MUSIC = Regex("music|musique|m[uú]sica|concert|clip|\\bhits?\\b|chart|karaok")
private val RX_MOVIE = Regex("film|movie|cin[ée]|pel[ií]cula|t[ée]l[ée]film|series?|s[ée]rie|drama|thriller|com[ée]die")
private val RX_DOC = Regex("doc|nature|histoire|history|discovery|science|animal|wild|voyage|travel|cuisine|cooking")

// Genre deviné à partir de la catégorie du guide puis du titre.
fun artTheme(cat: String, title: String): ArtTheme {
    val t = (cat + " | " + title).lowercase()
    if (t.isBlank() || t == " | ") return ArtTheme.NONE
    return when {
        RX_SPORT.containsMatchIn(t) -> ArtTheme.SPORT
        RX_NEWS.containsMatchIn(t) -> ArtTheme.NEWS
        RX_KIDS.containsMatchIn(t) -> ArtTheme.KIDS
        RX_MUSIC.containsMatchIn(t) -> ArtTheme.MUSIC
        RX_DOC.containsMatchIn(t) -> ArtTheme.DOC
        RX_MOVIE.containsMatchIn(t) -> ArtTheme.MOVIE
        else -> ArtTheme.NONE
    }
}

// Symbole au trait fin, à droite de l'image (le logo reste en bas à gauche, à sa place).
private fun DrawScope.drawSymbol(t: ArtTheme, col: Color) {
    val w = size.width; val h = size.height
    val sw = (h * 0.018f).coerceAtLeast(1.5f)
    val st = Stroke(sw)
    val cx = w * 0.70f; val cy = h * 0.50f; val r = h * 0.30f
    when (t) {
        ArtTheme.SPORT -> {
            // Terrain : cadre, ligne médiane, rond central, surfaces.
            val l = w * 0.40f; val tp = h * 0.16f; val rw = w * 0.56f; val rh = h * 0.68f
            drawRect(col, Offset(l, tp), Size(rw, rh), style = st)
            drawLine(col, Offset(l + rw / 2, tp), Offset(l + rw / 2, tp + rh), sw)
            drawCircle(col, rh * 0.2f, Offset(l + rw / 2, tp + rh / 2), style = st)
            drawRect(col, Offset(l, tp + rh * 0.28f), Size(rw * 0.14f, rh * 0.44f), style = st)
            drawRect(col, Offset(l + rw * 0.86f, tp + rh * 0.28f), Size(rw * 0.14f, rh * 0.44f), style = st)
        }
        ArtTheme.NEWS -> {
            // Micro.
            drawRoundRect(col, Offset(cx - r * 0.32f, cy - r * 0.95f), Size(r * 0.64f, r * 1.15f), CornerRadius(r * 0.32f), style = st)
            drawArc(col, 0f, 180f, false, Offset(cx - r * 0.6f, cy - r * 0.35f), Size(r * 1.2f, r * 0.95f), style = st)
            drawLine(col, Offset(cx, cy + r * 0.6f), Offset(cx, cy + r * 0.95f), sw)
            drawLine(col, Offset(cx - r * 0.35f, cy + r * 0.95f), Offset(cx + r * 0.35f, cy + r * 0.95f), sw)
        }
        ArtTheme.KIDS -> {
            // Étoile.
            val p = Path()
            for (i in 0 until 10) {
                val rr = if (i % 2 == 0) r else r * 0.45f
                val an = Math.toRadians((-90 + i * 36).toDouble())
                val x = cx + rr * Math.cos(an).toFloat(); val y = cy + rr * Math.sin(an).toFloat()
                if (i == 0) p.moveTo(x, y) else p.lineTo(x, y)
            }
            p.close(); drawPath(p, col, style = st)
        }
        ArtTheme.MUSIC -> {
            // Deux notes liées.
            drawCircle(col, r * 0.22f, Offset(cx - r * 0.45f, cy + r * 0.55f), style = st)
            drawCircle(col, r * 0.22f, Offset(cx + r * 0.45f, cy + r * 0.40f), style = st)
            drawLine(col, Offset(cx - r * 0.23f, cy + r * 0.55f), Offset(cx - r * 0.23f, cy - r * 0.6f), sw)
            drawLine(col, Offset(cx + r * 0.67f, cy + r * 0.40f), Offset(cx + r * 0.67f, cy - r * 0.75f), sw)
            drawLine(col, Offset(cx - r * 0.23f, cy - r * 0.6f), Offset(cx + r * 0.67f, cy - r * 0.75f), sw * 2f)
        }
        ArtTheme.MOVIE -> {
            // Pellicule.
            val l = w * 0.46f; val tp = h * 0.24f; val rw = w * 0.46f; val rh = h * 0.52f
            drawRect(col, Offset(l, tp), Size(rw, rh), style = st)
            for (i in 0 until 6) {
                val x = l + rw * (0.06f + i * 0.16f)
                drawRect(col, Offset(x, tp + rh * 0.07f), Size(rw * 0.08f, rh * 0.11f))
                drawRect(col, Offset(x, tp + rh * 0.82f), Size(rw * 0.08f, rh * 0.11f))
            }
            drawLine(col, Offset(l + rw / 3, tp + rh * 0.25f), Offset(l + rw / 3, tp + rh * 0.75f), sw)
            drawLine(col, Offset(l + rw * 2 / 3, tp + rh * 0.25f), Offset(l + rw * 2 / 3, tp + rh * 0.75f), sw)
        }
        ArtTheme.DOC -> {
            // Globe.
            drawCircle(col, r, Offset(cx, cy), style = st)
            drawOval(col, Offset(cx - r * 0.45f, cy - r), Size(r * 0.9f, r * 2f), style = st)
            drawLine(col, Offset(cx - r, cy), Offset(cx + r, cy), sw)
            drawLine(col, Offset(cx - r * 0.86f, cy - r * 0.5f), Offset(cx + r * 0.86f, cy - r * 0.5f), sw)
            drawLine(col, Offset(cx - r * 0.86f, cy + r * 0.5f), Offset(cx + r * 0.86f, cy + r * 0.5f), sw)
        }
        ArtTheme.NONE -> {
            // Anneaux fins (comme le fond d'origine).
            val c = Offset(w * 0.96f, h * 1.02f)
            for (i in 1..3) drawCircle(col, h * (0.30f + i * 0.17f), c, style = st)
        }
    }
}

// Couleur principale d'un logo : la teinte colorée la plus présente (pixels transparents, blancs, noirs et gris ignorés).
// Calculée une fois par logo (image réduite à 48 px), gardée en mémoire. Unspecified = logo sans vraie couleur.
object LogoColor {
    private val mem = java.util.concurrent.ConcurrentHashMap<String, Int>()
    fun cached(url: String): Color? = mem[url]?.let { if (it == 0) Color.Unspecified else Color(it) }
    suspend fun get(c: android.content.Context, url: String): Color? {
        mem[url]?.let { return if (it == 0) Color.Unspecified else Color(it) }
        val v = withContext(Dispatchers.IO) {
            try {
                val req = coil.request.ImageRequest.Builder(c).data(url).size(48, 48).allowHardware(false).build()
                val d = (coil.Coil.imageLoader(c).execute(req) as? coil.request.SuccessResult)?.drawable ?: return@withContext null
                val bmp = (d as? android.graphics.drawable.BitmapDrawable)?.bitmap
                    ?: android.graphics.Bitmap.createBitmap(48, 48, android.graphics.Bitmap.Config.ARGB_8888).also { b ->
                        val cv = android.graphics.Canvas(b); d.setBounds(0, 0, 48, 48); d.draw(cv)
                    }
                dominant(bmp)
            } catch (e: Exception) { null }
        } ?: return null
        mem[url] = v
        return if (v == 0) Color.Unspecified else Color(v)
    }
    private fun dominant(b: android.graphics.Bitmap): Int {
        val bins = FloatArray(12); val rs = FloatArray(12); val gs = FloatArray(12); val bs = FloatArray(12)
        val hsv = FloatArray(3)
        val w = b.width; val h = b.height
        val px = IntArray(w * h); b.getPixels(px, 0, w, 0, 0, w, h)
        for (p in px) {
            if (android.graphics.Color.alpha(p) < 140) continue
            android.graphics.Color.colorToHSV(p, hsv)
            if (hsv[1] < 0.28f || hsv[2] < 0.22f) continue
            val i = ((hsv[0] / 30f).toInt()).coerceIn(0, 11)
            val wgt = hsv[1] * hsv[2]
            bins[i] += wgt
            rs[i] += android.graphics.Color.red(p) * wgt; gs[i] += android.graphics.Color.green(p) * wgt; bs[i] += android.graphics.Color.blue(p) * wgt
        }
        val best = bins.indices.maxByOrNull { bins[it] } ?: return 0
        if (bins[best] < px.size * 0.02f) return 0
        val k = bins[best]
        return android.graphics.Color.rgb((rs[best] / k).toInt().coerceIn(0, 255), (gs[best] / k).toInt().coerceIn(0, 255), (bs[best] / k).toInt().coerceIn(0, 255))
    }
}


// ---- Vignette d'un programme (direct, replay, enregistrements) ----
// Image large : remplit le cadre (comme avant). Affiche carrée ou verticale (certains fournisseurs) : entière au centre,
// sur un fond flou de la même image, comme Apple TV / Plex. Le flou d'Android 12 n'existe pas sur Android 11 :
// on agrandit une toute petite version de l'image (24 px), ce qui donne le même effet doux.
object PicShape {
    // Rapport largeur / hauteur déjà vu pour chaque image (pas de saut au deuxième affichage).
    val ratio = java.util.concurrent.ConcurrentHashMap<String, Float>()
}

@Composable
fun ProgPic(model: Any?, modifier: Modifier = Modifier) {
    val key = (if (model is coil.request.ImageRequest) model.data else model)?.toString().orEmpty()
    var r by androidx.compose.runtime.remember(key) { androidx.compose.runtime.mutableStateOf(PicShape.ratio[key] ?: 0f) }
    // 0 = pas encore connu : on remplit, comme avant.
    val wide = r == 0f || r >= 1.45f
    val ctx = LocalContext.current
    Box(modifier) {
        if (!wide) {
            val small = androidx.compose.runtime.remember(key) {
                coil.request.ImageRequest.Builder(ctx).data(key).size(24, 24).precision(coil.size.Precision.EXACT).build()
            }
            coil.compose.AsyncImage(
                model = small, contentDescription = null, modifier = Modifier.matchParentSize(),
                contentScale = androidx.compose.ui.layout.ContentScale.Crop, filterQuality = androidx.compose.ui.graphics.FilterQuality.Low
            )
            Box(Modifier.matchParentSize().background(Color.Black.copy(alpha = 0.35f)))
        }
        coil.compose.AsyncImage(
            model = model, contentDescription = null, modifier = Modifier.matchParentSize(),
            contentScale = if (wide) androidx.compose.ui.layout.ContentScale.Crop else androidx.compose.ui.layout.ContentScale.Fit,
            onSuccess = { st ->
                val sz = st.painter.intrinsicSize
                if (sz.width > 0f && sz.height > 0f && sz.width.isFinite() && sz.height.isFinite()) {
                    val v = sz.width / sz.height
                    PicShape.ratio[key] = v
                    if (v != r) r = v
                }
            }
        )
    }
}
