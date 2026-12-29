package com.example.iptvtv

import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import kotlinx.coroutines.launch
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// En-tête "barre de verre" (guide, replay) : les onglets sont dans une seule barre arrondie et translucide ;
// l'onglet choisi est une pastille pleine de la couleur du thème. Tout suit le thème (4 thèmes + contraste élevé).

// Même arrondi que les tuiles du guide (9 dp) : onglets moins "pilule".
private val PILL get() = RoundedCornerShape(9.dp)

// Fond plein de l'onglet choisi, et couleur du texte posé dessus (sombre sur une couleur claire, blanc sinon).
fun pillFill(): Color = if (Th.atelier) Color(0xFF9E2416) else if (Th.solidFocus) Th.focusBg else Th.sel
fun pillInk(): Color = if (Th.atelier) Color(0xFFFFF4DC) else if (Th.solidFocus) Th.focusText else if (Th.sel.luminance() > 0.45f) Color(0xFF111418) else Color.White

// Titre de l'écran avec le jour et l'heure en petit dessous.
@Composable
fun PillTitle(title: String, nowMs: Long) {
    Column {
        Text(tr(title), color = Th.text, fontSize = 24.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, softWrap = false, lineHeight = 26.sp)
        Text(
            SimpleDateFormat("EEE d MMM · HH:mm", Lang.loc).format(Date(nowMs)),
            color = Th.sub, fontSize = 12.sp, maxLines = 1, softWrap = false
        )
    }
}

// La barre : fond translucide, fin liseré. Fondu à gauche / à droite SEULEMENT s'il reste des onglets cachés de ce côté
// (au bout de la liste, le dernier onglet est net).
// Onglet qui a le focus dans la barre (s'il s'ouvre au survol) : le soulignement doré le suit tout de suite,
// sans attendre que la page change (comme la petite barre dorée des menus de gauche).
class PillBarState {
    private val st = androidx.compose.runtime.mutableStateOf<Any?>(null)
    var focusTab: Any?
        get() = st.value
        set(v) { st.value = v }
}
val LocalPillBar = androidx.compose.runtime.compositionLocalOf<PillBarState?> { null }

@Composable
fun PillMark(follows: Boolean, focused: Boolean, selected: Boolean, bar: PillBarState? = LocalPillBar.current): Boolean {
    val key = androidx.compose.runtime.remember { Any() }
    if (bar != null && follows) {
        androidx.compose.runtime.DisposableEffect(focused) {
            if (focused) bar.focusTab = key
            onDispose { if (bar.focusTab === key) bar.focusTab = null }
        }
    }
    val ft = bar?.focusTab
    return if (ft != null) ft === key else selected
}

@Composable
fun PillBar(modifier: Modifier = Modifier, fadeStart: Boolean = false, fadeEnd: Boolean = false, content: @Composable () -> Unit) {
    val barState = androidx.compose.runtime.remember { PillBarState() }
    val fs by androidx.compose.animation.core.animateFloatAsState(if (fadeStart) 1f else 0f, label = "pillFadeS")
    val fe by androidx.compose.animation.core.animateFloatAsState(if (fadeEnd) 1f else 0f, label = "pillFadeE")
    Box(
        modifier.clip(RoundedCornerShape(13.dp))
            .background(Th.text.copy(alpha = 0.07f))
            .softEdge(RoundedCornerShape(13.dp), Th.text.copy(alpha = 0.10f))
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .drawWithContent {
                drawContent()
                if (fs > 0.01f || fe > 0.01f) {
                    val e = (48.dp.toPx() / size.width).coerceIn(0.01f, 0.3f)
                    drawRect(
                        Brush.horizontalGradient(
                            0f to Color.Black.copy(alpha = 1f - fs), e to Color.Black,
                            1f - e to Color.Black, 1f to Color.Black.copy(alpha = 1f - fe)
                        ),
                        blendMode = BlendMode.DstIn
                    )
                }
            }
            .padding(horizontal = 4.dp, vertical = 2.dp),
        contentAlignment = Alignment.CenterStart
    ) { androidx.compose.runtime.CompositionLocalProvider(LocalPillBar provides barState) { content() } }
}

// Un onglet.
// - focus (on se déplace dessus) : pastille pleine de la couleur du thème ;
// - choisi : texte clair en gras + soulignement lumineux, sans boîte autour ;
// - les deux : pastille pleine, soulignée de la couleur du texte posé dessus.
// globe = petite icône de globe devant le texte (onglet pays). "active" n'est plus utilisé (gardé pour les appels existants).
// Logo avec un fin contour d'ombre autour de sa forme (pas de bloc) : copies sombres décalées tout autour, puis le logo.
// Fonctionne sur toutes les versions d'Android (le flou n'existe qu'à partir d'Android 12).
@Composable
fun ShadowLogo(url: String, invert: Boolean, modifier: Modifier, halo: Boolean,
    // Place du logo, si elle est connue : tous les logos y ont la même taille à l'œil (voir EvenLogo).
    w: androidx.compose.ui.unit.Dp = 0.dp, h: androidx.compose.ui.unit.Dp = 0.dp) {
    val img: Any = if (w > 0.dp && h > 0.dp) evenLogoReq(url, w, h) else url
    Box(modifier.logoPlate()) {
        if (halo && !Th.white) {
            val d = 1.3.dp
            val shade = androidx.compose.ui.graphics.ColorFilter.tint(Color(0xB30E1116))
            for ((dx, dy) in listOf(-1f to 0f, 1f to 0f, 0f to -1f, 0f to 1f, -0.7f to -0.7f, 0.7f to 0.7f, -0.7f to 0.7f, 0.7f to -0.7f)) {
                coil.compose.AsyncImage(
                    model = img, contentDescription = null, colorFilter = shade,
                    modifier = Modifier.fillMaxSize().offset(d * dx, d * dy), contentScale = androidx.compose.ui.layout.ContentScale.Fit
                )
            }
        }
        coil.compose.AsyncImage(
            model = img, contentDescription = null, colorFilter = invFilter(invert),
            modifier = Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.Fit
        )
    }
}

@Composable
fun PillTab(label: String, selected: Boolean, focused: Boolean, modifier: Modifier = Modifier, active: Boolean = true, globe: Boolean = false, icon: String = "", invert: Boolean = false, hPad: androidx.compose.ui.unit.Dp = 16.dp, suffix: String = "", compact: Boolean = false, follows: Boolean = !globe,
    leading: (@Composable () -> Unit)? = null) {
    val fill = pillFill()
    val mark = PillMark(follows, focused, selected)
    Box(
        modifier
            .graphicsLayer {
                // Légère lueur de la couleur du thème sous la pastille du focus.
                if (focused && !Th.atelier) {
                    shadowElevation = 8.dp.toPx()
                    shape = PILL
                    clip = false
                    ambientShadowColor = fill
                    spotShadowColor = fill
                }
            }
            .clip(PILL)
            .background(if (focused) fill else Color.Transparent).cloth(focused)
            // Sélecteur blanc : même cadre verre fin que la tuile choisie du guide.
            .then(if (focused) Modifier.glassFrame(PILL, width = 2.dp) else Modifier)
            // Pastille plus fine (moins haute).
            // compact (saisons d'une série) : encore plus fine.
            .padding(start = hPad, end = hPad, top = if (compact) 1.dp else 3.dp, bottom = if (compact) 0.dp else 2.dp),
        contentAlignment = Alignment.Center
    ) {
        val ink = if (focused) pillInk() else if (mark) Th.text else Th.text.copy(alpha = 0.72f)
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (globe) {
                    GlobeIcon(ink, Modifier.size(15.dp))
                    Spacer(Modifier.width(7.dp))
                }
                // Petit élément devant le nom (ex. logo de la compétition dans Football).
                if (leading != null) { leading(); Spacer(Modifier.width(7.dp)) }
                // Petit logo de la chaîne (Replay).
                if (icon.isNotBlank()) {
                    // Contraste élevé : la pastille du focus est blanche, le logo reçoit un fin contour d'ombre (sinon un logo blanc disparaît).
                    ShadowLogo(icon, invert, Modifier.size(28.dp, 17.dp), halo = focused && Th.paleFocus, w = 28.dp, h = 17.dp)
                    Spacer(Modifier.width(7.dp))
                }
                Text(
                    label, color = ink, fontSize = if (compact) 14.sp else 15.sp, maxLines = 1, softWrap = false,
                    fontWeight = if (focused || mark) FontWeight.ExtraBold else FontWeight.Medium
                )
                // Petit complément atténué (ex. nombre de résultats).
                if (suffix.isNotEmpty()) Text("  $suffix", color = ink.copy(alpha = 0.6f), fontSize = 14.sp, maxLines = 1, softWrap = false)
            }
            // Soulignement lumineux de la catégorie choisie (place toujours réservée : rien ne bouge).
            Box(
                Modifier.padding(top = if (compact) 1.dp else 2.dp).width(24.dp).height(if (compact) 2.dp else 3.dp).clip(RoundedCornerShape(2.dp))
                    // Doré (comme la barre des menus de gauche) ; sur la pastille du focus, la couleur du texte posé dessus.
                    .background(if (!mark) Color.Transparent else if (focused) ink else Th.sel)
            )
        }
    }
}

// Petit globe au trait (cercle, équateur, méridien).
@Composable
fun GlobeIcon(col: Color, modifier: Modifier = Modifier) {
    androidx.compose.foundation.Canvas(modifier) {
        val sw = size.minDimension * 0.10f
        val st = androidx.compose.ui.graphics.drawscope.Stroke(width = sw)
        val r = size.minDimension / 2f - sw / 2f
        drawCircle(col, r, style = st)
        drawLine(col, androidx.compose.ui.geometry.Offset(center.x - r, center.y), androidx.compose.ui.geometry.Offset(center.x + r, center.y), sw)
        drawOval(col, androidx.compose.ui.geometry.Offset(center.x - r * 0.45f, center.y - r), androidx.compose.ui.geometry.Size(r * 0.9f, r * 2f), style = st)
    }
}

// Fin séparateur vertical dans la barre (après l'onglet pays).
@Composable
fun PillDivider() {
    Box(Modifier.padding(horizontal = 6.dp).width(1.dp).height(22.dp).rule(Th.text.copy(alpha = 0.22f)))
}

// Cadre "verre" de l'élément choisi (cartes, tuiles) : reflet clair en haut + cadre fin en dégradé.
// Contraste élevé : dégradé acier ; autres thèmes : couleur du thème avec deux reflets clairs. g = 0..1 (fondu).
fun Modifier.glassFrame(shape: androidx.compose.ui.graphics.Shape, g: Float = 1f, width: androidx.compose.ui.unit.Dp = 3.dp): Modifier =
    if (g <= 0.01f) this
    else if (Th.atelier) this.artFrame(shape, g)
    // Cadre du thème (comme avant) + petit éclat de verre par-dessus, posé sur le cadre (réglage "Selection shine").
    // (sélections rectangulaires seulement : les ronds gardent leur cadre seul)
    else if (Th.shine && shape !== CircleShape && shape !== Round)
        // L'éclat est le modificateur extérieur : il se dessine après (donc au-dessus) le cadre.
        this.drawWithContent { drawContent(); drawGlint(shape, g, width.toPx(), false) }.glassFrameOld(shape, g, width)
    else this.glassFrameOld(shape, g, width)

fun Modifier.glassFrameOld(shape: androidx.compose.ui.graphics.Shape, g: Float = 1f, width: androidx.compose.ui.unit.Dp = 3.dp): Modifier =
    if (g <= 0.01f) this else this
        .drawWithContent {
            drawContent()
            // Dans la forme du cadre (coins arrondis) : un rectangle dépassait en petits triangles hors des coins du haut.
            drawOutline(shape.createOutline(size, layoutDirection, this), Brush.verticalGradient(0f to Color.White.copy(alpha = 0.12f * g), 0.4f to Color.Transparent))
        }
        .border(
            width,
            Brush.linearGradient(
                if (Th.solidFocus) Th.rim.map { it.copy(alpha = g) }
                else listOf(
                    Th.sel, androidx.compose.ui.graphics.lerp(Th.sel, Color.White, 0.65f),
                    Th.sel, androidx.compose.ui.graphics.lerp(Th.sel, Color.White, 0.35f)
                ).map { it.copy(alpha = g) },
                start = androidx.compose.ui.geometry.Offset.Zero, end = androidx.compose.ui.geometry.Offset.Infinite
            ),
            shape
        )

// Reflet "verre" de la sélection (comme Sky Glass / les skins Enigma2) : un tout petit éclat sur le bord du haut,
// juste à droite de l'arrondi du coin, qui s'efface en quelques dizaines de dp ; le reste du cadre est un fil à peine visible.
// Réglage Display → "Selection shine" (Th.shine) : désactivé, chaque sélection reprend son ancien cadre.
fun androidx.compose.ui.graphics.drawscope.DrawScope.drawGlint(
    shape: androidx.compose.ui.graphics.Shape, g: Float, sw: Float, glow: Boolean, base: Boolean = false
) {
    val w = size.width
    // Point de l'éclat : sur le bord du haut, à droite de l'arrondi (comme le reflet d'une lumière au-dessus de la TV).
    val p = androidx.compose.ui.geometry.Offset(minOf(30.dp.toPx(), w * 0.25f), 0f)
    if (glow) {
        // Petit halo plat juste au-dessus du point (46 × 10 dp), qui s'efface jusqu'à son bord.
        val gw = 46.dp.toPx(); val gh = 10.dp.toPx()
        val gc = androidx.compose.ui.geometry.Offset(p.x, -2.dp.toPx())
        withTransform({ scale(1f, gh / gw, gc) }) {
            drawCircle(
                Brush.radialGradient(
                    0f to Color.White.copy(alpha = 0.22f * g), 0.5f to Color.White.copy(alpha = 0.06f * g), 1f to Color.Transparent,
                    center = gc, radius = gw / 2f
                ),
                radius = gw / 2f, center = gc
            )
        }
    }
    val outline = shape.createOutline(androidx.compose.ui.geometry.Size(w - sw, size.height - sw), layoutDirection, this)
    translate(sw / 2f, sw / 2f) {
        // Fil du cadre, à peine visible (acier en Contraste élevé, pour rester net sur la carte claire).
        if (base) drawOutline(
            outline, if (Th.solidFocus && !Th.tinted) Color(0xFF55627A).copy(alpha = 0.55f * g) else Color.White.copy(alpha = 0.12f * g),
            style = androidx.compose.ui.graphics.drawscope.Stroke(sw)
        )
        // Éclat : petit, sur ~50 dp du bord du haut.
        drawOutline(
            outline,
            Brush.radialGradient(
                0f to Color.White.copy(alpha = 0.80f * g), 0.35f to Color.White.copy(alpha = 0.30f * g), 1f to Color.Transparent,
                center = p, radius = 50.dp.toPx()
            ),
            style = androidx.compose.ui.graphics.drawscope.Stroke(sw)
        )
    }
}

// Éclat du bord des panneaux (comme la barre du match) : vif sur un coin du haut, plus discret sur le coin opposé du bas.
// mirror = coin haut droit + bas gauche (bandeau d'info : la vignette couvre le coin haut gauche). Suit "Selection shine".
fun androidx.compose.ui.graphics.drawscope.DrawScope.drawEdgeLight(shape: androidx.compose.ui.graphics.Shape, mirror: Boolean = false) {
    if (!Th.shine || Th.tinted || Th.atelier) return     // Neon : traits nets, sans reflets
    val sw = 1.5.dp.toPx()
    withTransform({ if (mirror) scale(-1f, 1f) }) { drawGlint(shape, 1f, sw, false) }
    withTransform({ if (mirror) scale(1f, -1f) else rotate(180f) }) { drawGlint(shape, 0.55f, sw, false) }
}
fun Modifier.edgeLight(shape: androidx.compose.ui.graphics.Shape, mirror: Boolean = false): Modifier =
    this.drawWithContent { drawContent(); drawEdgeLight(shape, mirror) }

// Halo de la sélection (cartes de l'accueil, affiches et vignettes VOD) : la vraie ombre d'Android, teintée de la couleur
// du thème (blanche en Contraste élevé) au lieu du noir : la carte semble éclairée, avec un flou doux fait par la puce graphique.
// Comme la pastille choisie du guide. À placer AVANT .clip(shape). Suit le réglage "Selection shine".
fun Modifier.selGlow(shape: androidx.compose.ui.graphics.Shape, on: Boolean): Modifier =
    if (!on || !Th.shine || Th.atelier) this else this.graphicsLayer {
        // Halo fin et égal tout autour : seulement l'ombre "ambiante" (la même sur les 4 bords) ; l'ombre "projetée",
        // plus grande en dessous, est désactivée -> aussi fin en bas que sur les côtés.
        shadowElevation = 5.dp.toPx()
        this.shape = shape
        clip = false
        ambientShadowColor = (if (Th.solidFocus) Th.focusBg else Th.sel).copy(alpha = 0.85f)
        spotShadowColor = Color.Transparent
    }

// Version "modificateur" : à placer AVANT .clip(shape) (le halo dépasse au-dessus). glow = false dans les listes.
fun Modifier.shine(shape: androidx.compose.ui.graphics.Shape, g: Float = 1f, width: androidx.compose.ui.unit.Dp = 1.5.dp, glow: Boolean = true): Modifier =
    if (g <= 0.01f) this else this.drawWithContent {
        drawContent()
        drawGlint(shape, g, width.toPx(), false)
    }.then(if (glow) Modifier.drawBehind { drawGlintGlow(g) } else Modifier)

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawGlintGlow(g: Float) {
    val gw = 46.dp.toPx(); val gh = 10.dp.toPx()
    val gc = androidx.compose.ui.geometry.Offset(minOf(30.dp.toPx(), size.width * 0.25f), -2.dp.toPx())
    withTransform({ scale(1f, gh / gw, gc) }) {
        drawCircle(
            Brush.radialGradient(
                0f to Color.White.copy(alpha = 0.22f * g), 0.5f to Color.White.copy(alpha = 0.06f * g), 1f to Color.Transparent,
                center = gc, radius = gw / 2f
            ),
            radius = gw / 2f, center = gc
        )
    }
}

// ---------------------------------------------------------------------------
// Rebond en bout de rangée (comme Google TV / Apple TV) : Droite sur la dernière carte
// pousse la rangée de quelques dp puis elle revient : on sent la fin, rien d'autre ne bouge.
// ---------------------------------------------------------------------------
class EdgeBump {
    val x = androidx.compose.animation.core.Animatable(0f)
    private var job: kotlinx.coroutines.Job? = null
    fun hit(scope: kotlinx.coroutines.CoroutineScope, px: Float) {
        if (job?.isActive == true) return
        job = scope.launch {
            x.animateTo(px, androidx.compose.animation.core.tween(80))
            x.animateTo(0f, androidx.compose.animation.core.spring(dampingRatio = 0.45f, stiffness = 700f))
        }
    }
}
fun Modifier.bump(b: EdgeBump): Modifier = this.graphicsLayer { translationX = b.x.value }


// Carte avec un texte sous l'image (accueil, replay, enregistrements) : l'ombre de la carte choisie a des coins arrondis
// et dépasse un peu du texte (avant : l'effet d'Android, un rectangle à angles droits).
@Composable
fun Modifier.cardClick(f: Boolean, onClick: () -> Unit): Modifier = this.drawBehind {
    if (f) {
        val m = 4.dp.toPx()
        drawRoundRect(
            Color.Black.copy(alpha = 0.12f), topLeft = androidx.compose.ui.geometry.Offset(-m, -m),
            size = androidx.compose.ui.geometry.Size(size.width + 2 * m, size.height + 2 * m),
            cornerRadius = cornerR(14.dp.toPx())
        )
    }
}.clickable(androidx.compose.runtime.remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, null) { onClick() }

// Rangée qui va jusqu'au bord droit de l'écran : la carte qui dépasse s'efface en douceur (au lieu d'être coupée net),
// seulement s'il reste des cartes à droite (comme la liste horizontale des chaînes).
fun Modifier.fadeEnd(st: androidx.compose.foundation.lazy.LazyListState): Modifier = this
    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
    .drawWithContent {
        drawContent()
        if (st.canScrollForward) {
            val e = ((if (Th.deep) 28.dp else 64.dp).toPx() / size.width).coerceIn(0.01f, 0.3f)
            drawRect(Brush.horizontalGradient(0f to Color.Black, 1f - e to Color.Black, 1f to Color.Transparent), blendMode = BlendMode.DstIn)
        }
    }

// Part d'image visible à la fraction t du fondu (0 : noir, 1 : image entière). Départ et arrivée sans cassure : pas de bord visible.
// lift < 1 : l'image monte plus vite au début.
internal fun softPart(t: Float, lift: Float = 1f): Float {
    val x = t.coerceIn(0f, 1f)
    return Math.pow((x * x * x * (x * (6f * x - 15f) + 10f)).toDouble(), lift.toDouble()).toFloat().coerceIn(0f, 1f)
}
// Fondu doux : c plein en « dark », transparent en « clear » (dans un sens ou dans l'autre), fractions de 0 à 1. a : force du voile.
fun softStops(c: Color, dark: Float, clear: Float, lift: Float = 1f, a: Float = 1f): Array<Pair<Float, Color>> {
    val l = (0..14).map { i -> val t = i / 14f; Pair(dark + (clear - dark) * t, c.copy(alpha = c.alpha * a * (1f - softPart(t, lift)))) }
    val up = if (dark <= clear) l else l.reversed()
    // Au-delà des deux bouts : la même valeur.
    return (listOf(Pair(0f, up.first().second)) + up.filter { it.first > 0f && it.first < 1f } + Pair(1f, up.last().second)).toTypedArray()
}
