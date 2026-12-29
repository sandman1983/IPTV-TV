package com.example.iptvtv

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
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
            modifier.clipToBounds()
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
    val base = logoCol?.takeIf { it != Color.Unspecified } ?: theme.col ?: (if (Th.tinted) Color(0xFF55601F) else Color(0xFF7A5A1E))
    Box(
        // Le dessin reste dans la place de l'image (dans Neon, les cercles débordaient sur le nom et le titre de la carte).
        modifier.clipToBounds()
            .background(Brush.linearGradient(listOf(shade(base, 0.62f), shade(base, 0.30f), shade(base, 0.14f)), start = Offset.Zero, end = Offset.Infinite))
            .drawBehind {
                // Lueur de la couleur en haut à droite : de la profondeur plutôt qu'un aplat.
                val g = Offset(size.width * 0.86f, size.height * 0.08f)
                drawCircle(Brush.radialGradient(listOf(lighten(base).copy(alpha = 0.38f), Color.Transparent), center = g, radius = size.width * 0.62f), radius = size.width * 0.62f, center = g)
                drawSymbol(theme, Color.White.copy(alpha = 0.22f))
            }
    )
}

// Le même fond, en image (rangée de l'accueil de la Shield).
suspend fun artBitmap(ctx: android.content.Context, logo: String, cat: String, title: String, w: Int, h: Int): android.graphics.Bitmap {
    val theme = artTheme(cat, title)
    val logoCol = if (logo.isBlank()) null else LogoColor.get(ctx, logo)
    val base = logoCol?.takeIf { it != Color.Unspecified } ?: theme.col ?: (if (Th.tinted) Color(0xFF55601F) else Color(0xFF7A5A1E))
    val b = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888)
    val cv = androidx.compose.ui.graphics.Canvas(android.graphics.Canvas(b))
    androidx.compose.ui.graphics.drawscope.CanvasDrawScope().draw(
        androidx.compose.ui.unit.Density(1f), androidx.compose.ui.unit.LayoutDirection.Ltr, cv, Size(w.toFloat(), h.toFloat())
    ) {
        drawRect(Brush.linearGradient(listOf(shade(base, 0.62f), shade(base, 0.30f), shade(base, 0.14f)), start = Offset.Zero, end = Offset.Infinite))
        val g = Offset(size.width * 0.86f, size.height * 0.08f)
        drawCircle(Brush.radialGradient(listOf(lighten(base).copy(alpha = 0.38f), Color.Transparent), center = g, radius = size.width * 0.62f), radius = size.width * 0.62f, center = g)
        drawSymbol(theme, Color.White.copy(alpha = 0.22f))
    }
    return b
}

private fun shade(c: Color, k: Float) = Color(c.red * k, c.green * k, c.blue * k, 1f)
private fun lighten(c: Color) = Color(c.red + (1f - c.red) * 0.25f, c.green + (1f - c.green) * 0.25f, c.blue + (1f - c.blue) * 0.25f, 1f)

enum class ArtTheme(val col: Color?) {
    // SPORT : sport non reconnu (coupe). Les autres sports ont leur symbole.
    SPORT(Color(0xFF1F7A52)), FOOT(Color(0xFF1F7A52)), TENNIS(Color(0xFFC85A28)), BASKET(Color(0xFFB85F1E)), RUGBY(Color(0xFF1E7882)),
    MOTOR(Color(0xFFBE2832)), BIKE(Color(0xFFB08A22)), GOLF(Color(0xFF328C3C)), BOX(Color(0xFF823CAA)),
    NEWS(Color(0xFF2456A0)), KIDS(Color(0xFFD9822B)), MUSIC(Color(0xFF7B4BC4)),
    MOVIE(Color(0xFF9E2B3A)), DOC(Color(0xFF1E8A8A)), NONE(null)
}

// Mots entiers seulement : « liga » ne doit pas être trouvé dans « obligation », ni « cycl » dans « encyclopedia ».
private fun words(s: String) = Regex("(?<![\\p{L}\\p{N}])(?:$s)(?![\\p{L}\\p{N}])")

private val RX_GOLF = words("golf|l?pga|ryder cup|dp world tour|augusta")
private val RX_RUGBY = words("rugby|top 14|pro d2|(?:six|6) nations|seis naciones|nfl|super bowl|american football|football am[ée]ricain|f[uú]tbol americano")
private val RX_BASKET = words("basket(?:[- ]?ball)?|baloncesto|w?nba|euroleague|euroligue|euroliga|acb|liga endesa|betclic [ée]lite|eurobasket")
// Sports sans symbole à eux : la coupe (vus avant le tennis et le football : « tennis de table », « Champions League de handball »).
private val RX_OTHER = words("handball|balonmano|volley(?:[- ]?ball)?|voleibol|hockey|cricket|athl[ée]tisme|athletics|atletismo|natation|swimming|nataci[oó]n|ski|esqu[ií]|biathl?on|" +
    "snooker|billard?|darts|fl[ée]chettes|dardos|judo|karat[ée]|escrime|esgrima|gymnasti\\w*|gimnasia|patinage|patinaje|surf|triathlon|triatl[oó]n|[ée]quitation|h[ií]pica|hippi(?:que|sme)|" +
    "olympi\\p{L}*|ol[ií]mpic\\p{L}*|table tennis|tennis de table|tenis de mesa|ping[- ]pong|badminton|baseball|b[ée]isbol")
private val RX_TENNIS = words("tennis|t[ée]nis|p[aá]del|roland[- ]garros|wimbledon|atp|wta|(?:coupe|copa) davis|davis cup|australian open|open d[’']australie|open de australia|us open")
private val RX_BIKE = words("cyclisme|cyclo-?cross|cycling|ciclismo|tour de france(?! d)|giro d[’e]? ?'?italia|vuelta (?:ciclista|a espa[ñn]a)|paris[- ]roubaix|paris[- ]nice|mil[aá]n?o?[- ]san[- ]remo|vtt|bmx|mountain bike")
private val RX_MOTOR = words("form(?:ula|ule) (?:1|2|3|one|e)|f[oó]rmula (?:1|2|3|uno|e)|f1|f2|moto ?gp|moto ?[23e]|(?:grand|gran) (?:prix|premio)|nascar|indycar|rall(?:y|ye)|wrc|superbikes?|motocross|supercross|" +
    "24 ?(?:h|heures|hours|horas)(?: du| de| of)? le mans|24 ?(?:h|heures) du mans|dakar|automovilismo|motociclismo|motorsports?|sports? m[ée]caniques?|auto-moto|karting")
private val RX_BOX = words("boxe|boxing|boxeo|mma|ufc|kick-?boxing|muay[- ]tha[iï]|wrestling|wwe|lucha libre")
private val RX_FOOT = words("foot(?:[- ]?ball)?|soccer|f[uú]tbol|futsal|la ?liga|liga|bundesliga|ligue [12]|premier league|champions league|ligue des champions|liga de campeones|" +
    "europa league|ligue europa|conference league|nations league|ligue des nations|serie a|copa del rey|coupe de france|coupe de la ligue|fa cup|carabao cup|efl|mls|eredivisie|uefa|fifa|supercopa|jornada|match of the day|el partidazo|(?:el )?cl[aá]sico|t[ée]l[ée]foot")
private val RX_SPORT = words("sports?|sportif|sportive|deportes?|deportiv[oa]s?|multi-?sports?|match|matches|partidos?|championnats?|championships?|campeonatos?|champions|league")
private val RX_VS = words("vs\\.?|v")
private val RX_NEWS = words("news|newsnight|infos?|informations?|informativos?|journal|actualit\\p{L}*|noticias|telediario|jt|d[ée]bats?|debates?|politi\\p{L}*|pol[ií]tica|m[ée]t[ée]o|weather")
private val RX_KIDS = words("kids|children\\p{L}*|enfants?|jeunesse|infantil(?:es)?|cartoons?|dessins? anim[ée]s?|animes?|animation|animaci[oó]n|juniors?")
private val RX_MUSIC = words("music\\p{L}*|musi(?:que|ques|cal|caux|cales)|m[uú]sicas?|concerts?|conciertos?|clips?|hits?|charts?|karaok\\p{L}*")
private val RX_MOVIE = words("films?|movies?|cin[ée]\\p{L}*|pel[ií]culas?|t[ée]l[ée]films?|series?|s[ée]ries?|dramas?|drames?|dramatiques?|thrillers?|com[ée]d(?:ie|ies|y|ia|ias)")
private val RX_DOC = words("docs?|document(?:ary|aries|aires?|al|ales)|natur(?:e|al|aleza)|histoires?|history|historia|discovery|sciences?|ciencia|animals?|animaux|animales|wild|wildlife|voyages?|viajes?|travel|cuisine|cooking|cocina")

// Genre deviné à partir de la catégorie du guide puis du titre.
fun artTheme(cat: String, title: String): ArtTheme {
    val k = cat.lowercase()
    val t = (cat + " | " + title).lowercase()
    if (t.isBlank() || t == " | ") return ArtTheme.NONE
    fun Regex.on(x: String) = containsMatchIn(x)
    // Un film ou une série dont le titre parle de sport reste un film.
    val film = RX_MOVIE.on(k) && !RX_SPORT.on(k)
    if (!film) {
        when {
            RX_GOLF.on(t) -> return ArtTheme.GOLF
            RX_RUGBY.on(t) -> return ArtTheme.RUGBY
            RX_BASKET.on(t) -> return ArtTheme.BASKET
            RX_OTHER.on(t) -> return ArtTheme.SPORT
            RX_TENNIS.on(t) -> return ArtTheme.TENNIS
            RX_BIKE.on(t) -> return ArtTheme.BIKE
            RX_MOTOR.on(t) -> return ArtTheme.MOTOR
            RX_BOX.on(t) -> return ArtTheme.BOX
            RX_FOOT.on(t) -> return ArtTheme.FOOT
            RX_SPORT.on(t) || (!RX_DOC.on(k) && RX_VS.on(t)) -> return ArtTheme.SPORT
        }
    }
    return when {
        RX_NEWS.on(t) -> ArtTheme.NEWS
        RX_KIDS.on(t) -> ArtTheme.KIDS
        RX_MUSIC.on(t) -> ArtTheme.MUSIC
        RX_DOC.on(t) && !film -> ArtTheme.DOC
        RX_MOVIE.on(t) -> ArtTheme.MOVIE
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
            // Coupe : un sport, sans savoir lequel.
            val a = r * 0.62f; val tp = cy - r * 0.98f
            val p = Path()
            p.moveTo(cx - a, tp); p.lineTo(cx + a, tp)
            p.cubicTo(cx + a, cy + r * 0.05f, cx + a * 0.55f, cy + r * 0.32f, cx, cy + r * 0.36f)
            p.cubicTo(cx - a * 0.55f, cy + r * 0.32f, cx - a, cy + r * 0.05f, cx - a, tp)
            p.close()
            for (d in listOf(-1f, 1f)) {
                p.moveTo(cx + d * a, tp + r * 0.2f)
                p.cubicTo(cx + d * a * 1.95f, tp + r * 0.1f, cx + d * a * 1.75f, cy + r * 0.02f, cx + d * a * 0.80f, cy - r * 0.02f)
            }
            drawPath(p, col, style = st)
            drawLine(col, Offset(cx, cy + r * 0.36f), Offset(cx, cy + r * 0.75f), sw * 2f)
            drawRect(col, Offset(cx - r * 0.5f, cy + r * 0.75f), Size(r, r * 0.24f), style = st)
        }
        ArtTheme.TENNIS -> {
            // Court vu de haut, filet au milieu.
            val l = w * 0.40f; val tp = h * 0.18f; val rw = w * 0.56f; val rh = h * 0.64f
            val y1 = tp + rh * 0.14f; val y2 = tp + rh * 0.86f; val x1 = l + rw * 0.24f; val x2 = l + rw * 0.76f
            drawRect(col, Offset(l, tp), Size(rw, rh), style = st)
            drawLine(col, Offset(l, y1), Offset(l + rw, y1), sw)
            drawLine(col, Offset(l, y2), Offset(l + rw, y2), sw)
            drawLine(col, Offset(x1, y1), Offset(x1, y2), sw)
            drawLine(col, Offset(x2, y1), Offset(x2, y2), sw)
            drawLine(col, Offset(x1, cy), Offset(x2, cy), sw)
            drawLine(col, Offset(l + rw / 2, tp - rh * 0.09f), Offset(l + rw / 2, tp + rh * 1.09f), sw * 2f)
        }
        ArtTheme.BASKET -> {
            // Ballon.
            val q = r * 1.1f; val dx = q * 0.714f; val dy = q * 0.70f
            drawCircle(col, q, Offset(cx, cy), style = st)
            drawLine(col, Offset(cx - q, cy), Offset(cx + q, cy), sw)
            drawLine(col, Offset(cx, cy - q), Offset(cx, cy + q), sw)
            val p = Path()
            for (d in listOf(-1f, 1f)) { p.moveTo(cx + d * dx, cy - dy); p.quadraticBezierTo(cx + d * q * 0.12f, cy, cx + d * dx, cy + dy) }
            drawPath(p, col, style = st)
        }
        ArtTheme.RUGBY -> {
            // Poteaux.
            val a = r * 0.62f
            for (d in listOf(-1f, 1f)) drawLine(col, Offset(cx + d * a, cy - r * 1.25f), Offset(cx + d * a, cy + r * 1.05f), sw * 1.5f)
            drawLine(col, Offset(cx - a, cy + r * 0.22f), Offset(cx + a, cy + r * 0.22f), sw * 1.5f)
            drawLine(col, Offset(cx - r * 1.5f, cy + r * 1.05f), Offset(cx + r * 1.5f, cy + r * 1.05f), sw)
        }
        ArtTheme.MOTOR -> {
            // Drapeau à damier.
            val x0 = cx - r * 0.95f; val y0 = cy - r * 0.95f; val s = r * 0.37f
            fun wv(i: Int) = Math.sin(i / 6.0 * Math.PI * 1.7).toFloat() * r * 0.13f
            drawLine(col, Offset(x0, y0 - r * 0.08f), Offset(x0, cy + r * 1.2f), sw * 1.5f)
            val sq = Path()
            for (i in 0 until 6) for (j in 0 until 4) if ((i + j) % 2 == 0) {
                sq.moveTo(x0 + i * s, y0 + j * s + wv(i)); sq.lineTo(x0 + (i + 1) * s, y0 + j * s + wv(i + 1))
                sq.lineTo(x0 + (i + 1) * s, y0 + (j + 1) * s + wv(i + 1)); sq.lineTo(x0 + i * s, y0 + (j + 1) * s + wv(i)); sq.close()
            }
            drawPath(sq, col)
            val p = Path()
            for (i in 0..6) if (i == 0) p.moveTo(x0, y0 + wv(0)) else p.lineTo(x0 + i * s, y0 + wv(i))
            for (i in 6 downTo 0) p.lineTo(x0 + i * s, y0 + 4 * s + wv(i))
            p.close(); drawPath(p, col, style = st)
        }
        ArtTheme.BIKE -> {
            // Roue.
            val q = r * 1.12f; val c = Offset(cx, cy)
            drawCircle(col, q, c, style = st); drawCircle(col, q * 0.86f, c, style = st); drawCircle(col, q * 0.13f, c, style = st)
            for (i in 0 until 16) {
                val a = i * Math.PI / 8
                drawLine(
                    col, Offset(cx + q * 0.13f * Math.cos(a).toFloat(), cy + q * 0.13f * Math.sin(a).toFloat()),
                    Offset(cx + q * 0.86f * Math.cos(a + 0.22).toFloat(), cy + q * 0.86f * Math.sin(a + 0.22).toFloat()), sw * 0.6f
                )
            }
        }
        ArtTheme.GOLF -> {
            // Drapeau, trou et balle.
            val b = cy + r * 0.85f; val tp = cy - r * 1.2f
            drawLine(col, Offset(cx, tp), Offset(cx, b), sw * 1.4f)
            val p = Path()
            p.moveTo(cx, tp); p.lineTo(cx + r, cy - r * 0.83f); p.lineTo(cx, cy - r * 0.46f)
            p.moveTo(cx - r * 1.5f, b + r * 0.30f); p.quadraticBezierTo(cx, b - r * 0.42f, cx + r * 1.5f, b + r * 0.30f)
            drawPath(p, col, style = st)
            drawOval(col, Offset(cx - r * 0.30f, b - r * 0.09f), Size(r * 0.60f, r * 0.18f), style = st)
            drawCircle(col, r * 0.09f, Offset(cx - r * 0.72f, b - r * 0.10f), style = st)
        }
        ArtTheme.BOX -> {
            // Ring : quatre poteaux, trois cordes.
            val fx = r * 1.45f; val bx = r * 0.95f; val fy = cy + r * 0.75f; val by = cy + r * 0.05f
            val px = listOf(cx - fx, cx + fx, cx + bx, cx - bx); val py = listOf(fy, fy, by, by); val ph = listOf(r * 1.35f, r * 1.35f, r * 0.95f, r * 0.95f)
            for (i in 0 until 4) {
                val n = (i + 1) % 4
                drawLine(col, Offset(px[i], py[i]), Offset(px[i], py[i] - ph[i]), sw * 1.5f)
                drawLine(col, Offset(px[i], py[i]), Offset(px[n], py[n]), sw)
                for (k in listOf(0.35f, 0.63f, 0.91f)) drawLine(col, Offset(px[i], py[i] - ph[i] * k), Offset(px[n], py[n] - ph[n] * k), sw * 0.75f)
            }
            drawRect(col, Offset(cx - fx, fy), Size(fx * 2, r * 0.25f), style = st)
        }
        ArtTheme.FOOT -> {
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
    // Adresses qui n'ont pas donné d'image : le fond de remplacement est là tout de suite, pendant qu'on réessaie.
    val bad: MutableSet<String> = java.util.Collections.newSetFromMap(java.util.concurrent.ConcurrentHashMap<String, Boolean>())
}

@Composable
fun ProgPic(model: Any?, modifier: Modifier = Modifier, crop: Boolean = false, alt: @Composable () -> Unit = { ArtBg() }) {
    val key = (if (model is coil.request.ImageRequest) model.data else model)?.toString().orEmpty()
    var r by androidx.compose.runtime.remember(key) { androidx.compose.runtime.mutableStateOf(PicShape.ratio[key] ?: 0f) }
    // 0 = pas encore connu : on remplit, comme avant.
    val wide = crop || r == 0f || r >= 1.45f
    // Lien cassé : « alt » à la place (le même fond que sans vignette), au lieu d'une carte vide.
    var broken by androidx.compose.runtime.remember(key) { androidx.compose.runtime.mutableStateOf(key in PicShape.bad) }
    val ctx = LocalContext.current
    Box(modifier) {
        if (broken) Box(Modifier.matchParentSize()) { alt() }
        if (!wide && !broken) {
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
            onError = { if (key.isNotBlank()) PicShape.bad.add(key); broken = true },
            onSuccess = { st ->
                PicShape.bad.remove(key); broken = false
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
