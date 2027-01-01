package com.example.iptvtv

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp

val LocalThemed = androidx.compose.runtime.compositionLocalOf { true }

// Ombre douce sous le petit texte posé sur la vidéo (bandeau d'info, mini lecteur) : lisible même sur une image claire.
private val TXT_SH = androidx.compose.ui.text.TextStyle(
    shadow = androidx.compose.ui.graphics.Shadow(Color.Black.copy(alpha = 0.85f), androidx.compose.ui.geometry.Offset(0f, 2f), 6f)
)
// Hauteur (px) du fondu du bandeau d'info, mesurée à son affichage : le mini lecteur reprend exactement le même fondu,
// à la même hauteur depuis le bas de l'écran (même s'il est plus grand).
object InfoFadeH { var px = 0f }

// Même fondu que le bandeau d'info, posé sur le bas de l'élément sur la hauteur du bandeau ; au-dessus, transparent.
fun androidx.compose.ui.Modifier.infoFadeSame(): androidx.compose.ui.Modifier = this.drawBehind {
    val h = if (InfoFadeH.px > 0f) InfoFadeH.px else 190.dp.toPx()
    val top = (size.height - h).coerceAtLeast(0f)
    drawRect(
        androidx.compose.ui.graphics.Brush.verticalGradient(
            0f to Color.Transparent, 0.30f to Th.bgBottom.copy(alpha = 0.70f), 0.65f to Th.bgBottom.copy(alpha = 0.91f), 1f to Th.bgBottom.copy(alpha = 0.97f),
            startY = top, endY = size.height
        )
    )
}

// Grande tuile flottante (bandeau d'info, mini lecteur) : même noir que les tuiles des listes,
// en un peu plus sombre (88 %), fin liseré "verre", coins arrondis.
val BIG_TILE: Color get() = if (Th.white) Color(0xF5F6F8FA) else if (Th.deep) Color(0xE6000000) else Th.night(0xEB)   // 92 %
// Bandeau d'info et mini lecteur toujours dans la tuile flottante, quel que soit le style de la liste des chaînes.
val bigTileOn: Boolean get() = true
// Bandeau d'info et mini lecteur dans la tuile : même haut (8 dp), même rangée (vignette, numéro, textes),
// et même zone du bas (40 dp : conseils du bandeau / barre + heures du mini lecteur) -> rien ne bouge en passant de l'un à l'autre.
val TILE_BOTTOM = 40.dp
fun androidx.compose.ui.Modifier.bigTile(): androidx.compose.ui.Modifier {
    val sh = RoundedCornerShape(20.dp)
    // 10 dp du bas, 24 dp des côtés.
    return this.padding(start = 24.dp, end = 24.dp, bottom = 10.dp)
        .then(if (Th.shine) androidx.compose.ui.Modifier.shine(sh) else androidx.compose.ui.Modifier).clip(sh).background(BIG_TILE)
        .glassEdge(sh)
}

// Fondu sous le bandeau : le dégradé d'origine, un peu plus sombre.
fun infoFade(): androidx.compose.ui.graphics.Brush = androidx.compose.ui.graphics.Brush.verticalGradient(
    0f to Color.Transparent, 0.30f to Th.bgBottom.copy(alpha = 0.70f), 0.65f to Th.bgBottom.copy(alpha = 0.91f), 1f to Th.bgBottom.copy(alpha = 0.97f)
)

// Nom de chaîne sur la vidéo : blanc, fin contour sombre + ombre douce (lisible même sur une image très claire).
@androidx.compose.runtime.Composable
fun OutlinedName(
    text: String, size: androidx.compose.ui.unit.TextUnit, modifier: androidx.compose.ui.Modifier = androidx.compose.ui.Modifier
) {
    androidx.compose.foundation.layout.Box(modifier) {
        androidx.compose.material3.Text(
            text, color = Color.Black.copy(alpha = 0.75f), fontSize = size, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
            maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            style = androidx.compose.ui.text.TextStyle(
                drawStyle = androidx.compose.ui.graphics.drawscope.Stroke(width = 3f, join = androidx.compose.ui.graphics.StrokeJoin.Round)
            )
        )
        androidx.compose.material3.Text(
            text, color = Color.White, fontSize = size, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
            maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, style = TXT_SH
        )
    }
}

// Thèmes : 0 = sombre (par défaut), 1 = clair, 2 = noir (Original), 7 High Contrast, 14 Neon (seuls Original, High Contrast et Neon sont proposés)
// Tous les écrans lisent ces couleurs ; quand le thème change, ils se redessinent tout seuls.
object Th {
    var mode by mutableStateOf(0)

    // Mode performance (liste des chaînes et guide graphique seulement) : pas de grossissement, fonds opaques.
    var perf by mutableStateOf(false)
    fun setPerf(ctx: Context, on: Boolean) {
        perf = on
        ctx.getSharedPreferences("iptv_player", 0).edit().putBoolean("perf", on).apply()
    }

    // Liste "Up next" de la liste des chaînes : true = lignes verticales (nouvelle), false = vignettes (ancienne).
    var upList by mutableStateOf(true)
    fun setUpList(ctx: Context, on: Boolean) {
        upList = on
        ctx.getSharedPreferences("iptv_player", 0).edit().putBoolean("uplist", on).apply()
    }

    // Liste des chaînes horizontale (cartes en bas de l'écran, catégories dessous) : 3e présentation.
    // Guide : colonne des chaînes. 0 logo + nom, 1 nom seul, 2 logo seul.
    var guideCh by mutableStateOf(0)
    fun setGuideCh(ctx: android.content.Context, m: Int) {
        guideCh = m
        ctx.getSharedPreferences("iptv_player", 0).edit().putInt("guidech", m).apply()
    }
    var strip by mutableStateOf(false)
    fun setStrip(ctx: Context, on: Boolean) {
        strip = on
        ctx.getSharedPreferences("iptv_player", 0).edit().putBoolean("strip", on).apply()
    }
    // Guide vertical (chaînes côte à côte), choisi avec le bouton rond du guide.
    var vguide by mutableStateOf(false)
    fun setVguide(ctx: Context, on: Boolean) {
        vguide = on
        ctx.getSharedPreferences("iptv_player", 0).edit().putBoolean("vguide", on).apply()
    }
    // Liste des chaînes « La page » (logos et page à lire).
    var page by mutableStateOf(false)
    fun setPage(ctx: Context, on: Boolean) {
        page = on
        ctx.getSharedPreferences("iptv_player", 0).edit().putBoolean("chpage", on).apply()
    }
    // Réglage Display → "Selection shine" : petit éclat de verre sur les sélections (désactivé = anciens cadres).
    var shine by mutableStateOf(true)
    fun setShine(ctx: Context, on: Boolean) {
        shine = on
        ctx.getSharedPreferences("iptv_player", 0).edit().putBoolean("shine", on).apply()
    }
    // Effet d'agrandissement des tuiles de la liste des chaînes (désactivé par défaut : plus fluide).
    var listGrow by mutableStateOf(false)
    fun setListGrow(ctx: Context, on: Boolean) {
        listGrow = on
        ctx.getSharedPreferences("iptv_player", 0).edit().putBoolean("listgrow", on).apply()
    }

    // Noms de chaînes écrits en capitales -> "Sky Cinema Action" (plus étroit, moins coupé).
    var niceNames by mutableStateOf(true)
    fun setNiceNames(ctx: Context, on: Boolean) {
        niceNames = on
        ctx.getSharedPreferences("iptv_player", 0).edit().putBoolean("nicenames", on).apply()
    }

    // Zones sombres : Accueil, mini lecteur et boîtes popup restent sombres même en thème clair.
    private var zones by mutableStateOf(0)
    // Écrans toujours sombres, même dans White (première ouverture de l'app).
    private var hard by mutableStateOf(0)
    fun enterHard() { hard++ }
    fun leaveHard() { if (hard > 0) hard-- }
    fun enterDark() { zones++ }
    fun leaveDark() { if (zones > 0) zones-- }
    private val eff: Int get() = if (mode == 1 && zones > 0) 0 else mode

    val light: Boolean get() = eff == 1
    // Thème clair essayé puis retiré (les fondus de l'app ne vont pas sur un fond clair) : toujours faux.
    val white: Boolean get() = false
    // Textes, traits et reflets blancs des thèmes sombres : encre sombre dans White.
    val w: Color get() = if (white) INK else Color.White
    fun w(a: Int): Color = w.copy(alpha = a / 255f)
    // Fin liseré « verre » : deux fois plus discret en sombre sur blanc.
    fun edge(a: Float): Color = if (white) INK.copy(alpha = a * 0.5f) else Color.White.copy(alpha = a)
    // Couleur de texte claire écrite pour un fond noir : assombrie dans White (encre si elle était presque blanche, gris sinon).
    fun dark(c: Color): Color = if (!white) c else if (c.red > 0.82f) INK else sub
    // Barre ou icône dorée posée sur une image ou un petit rond sombre : l'ambre foncé de White s'y verrait mal.
    val selPic: Color get() = if (white) Color(0xFFE8BC5A) else bar
    val err: Color get() = if (white) Color(0xFFB3261E) else Color(0xFFFFB4A9)
    // Texte posé sur la sélection pleine, et sur la couleur d'accent.
    val onFocus: Color get() = if (white) Color.White else Color(0xFF0E1116)
    val onSel: Color get() = if (white) Color.White else Color(0xFF0A0A0C)
    // Thème "High Contrast" : la sélection est un bloc blanc plein, texte noir.
    val solidFocus: Boolean get() = eff == 7 || tinted
    // Pastille du focus presque blanche (High Contrast) : un logo blanc posé dessus reçoit un contour ou devient sombre.
    val paleFocus: Boolean get() = eff == 7 || tinted
    // Fond des tuiles flottantes et des voiles posés sur la vidéo : noir. a = opacité, de 0 à 255.
    fun night(a: Int): Color = Color(a shl 24)
    // Thème Neon. (Les réglages « if (Th.tinted) » de l'app : fondus courts et légers, sélections en bloc plein.)
    val tinted: Boolean get() = eff == 14
    // Vrai noir et fondus courts : Neon et Caravage.
    val deep: Boolean get() = tinted || atelier
    // Voile clair d'une ligne choisie : presque rien dans Caravage (il la rendait grise ; la craie suffit).
    fun lift(a: Int): Color = if (atelier) Color(a / 4 shl 24 or 0xFFFFFF) else w(a)
    // Caravage (« atelier » dans le code et les réglages gardés) : voir Craft.kt.
    val atelier: Boolean get() = eff == 15
    // Partie remplie des barres d'avancement : la couleur de la sélection ; ocre dans Caravage.
    val bar: Color get() = if (atelier) barFill else sel
    // Voile posé sur la vidéo.
    val veil: Color get() = Color.Black
    // Voile léger de la couleur choisie sur une carte.
    fun wash(c: Color, a: Float): Color = c.copy(alpha = a)
    // Fonds gris foncé posés sur la vidéo (messages, pastilles) : celle du thème dans Neon.
    fun dusk(c: Color): Color = if (tinted) chip.copy(alpha = c.alpha) else c
    // Dernières couleurs chaudes hors palette : celle du thème dans Neon.
    fun warm(c: Color): Color = if (tinted) accentSoft else c
    // Couleur des noms de chaînes : l'accent du thème ; en High Contrast un bleu clair, pour les distinguer des programmes (blancs).
    val chanName: Color get() = if (eff == 7) Color(0xFF8CC8FF) else if (tinted) Color.White else sel
    // Liseré d'une sélection pleine : acier en High Contrast, uni dans Neon.
    val rim: List<Color> get() = if (tinted) listOf(focusBg, focusBg) else listOf(Color(0xFF6E7C92), Color(0xFFDCE3EE), Color(0xFF55627A), Color(0xFFAEB9C9))
    val black: Boolean get() = mode == 2

    fun load(ctx: Context) {
        // Mode performance, effet d'agrandissement de la liste et noms lisibles : réglages fixes (retirés de l'écran Display).
        perf = false
        upList = true // « List with thumbnails » retiré : toujours la liste simple
        // La roue et les pochettes, essayées puis retirées : retour aux cartes horizontales (une seule fois).
        ctx.getSharedPreferences("iptv_player", 0).let {
            if (it.getBoolean("chcovers", false) || it.getBoolean("chwheel", false)) it.edit().putBoolean("strip", true).putBoolean("chpage", false).apply()
            if (it.contains("chcovers") || it.contains("chwheel")) it.edit().remove("chcovers").remove("chwheel").apply()
        }
        strip = ctx.getSharedPreferences("iptv_player", 0).getBoolean("strip", false)
        vguide = ctx.getSharedPreferences("iptv_player", 0).getBoolean("vguide", false)
        page = !strip && ctx.getSharedPreferences("iptv_player", 0).getBoolean("chpage", false)
        shine = true  // toujours actif (le réglage a été retiré)
        guideCh = ctx.getSharedPreferences("iptv_player", 0).getInt("guidech", 0)
        niceNames = true
        listGrow = false
        mode = when (ctx.getSharedPreferences("iptv_player", 0).getString("theme", "black")) {
            // Deux thèmes : Original (ex-Black) et High Contrast. Les anciens choix (Dark, Midnight Teal…) reviennent à Original.
            "contrast" -> 7
            "neon" -> 14
            "atelier" -> 15
            // Projecteur essayé le 29/12 puis retiré : revient à Original.
            // Electric, Sunset, Midnight Sapphire, Midnight Ruby, Frost, Cinema et Nebula retirés : reviennent à Original.
            else -> 2
        }
    }

    fun set(ctx: Context, m: Int) {
        mode = m
        ctx.getSharedPreferences("iptv_player", 0).edit()
            .putString("theme", when (m) { 1 -> "light"; 2 -> "black"; 3 -> "slate"; 4 -> "sky"; 5 -> "teal"; 6 -> "amber"; 7 -> "contrast"; 14 -> "neon"; 15 -> "atelier"; 10 -> "aurora"; else -> "dark" }).apply()
    }

    // 5 = Midnight Teal, 6 = Amber Noir : couleurs dans TEAL / AMBER ci-dessous (sinon reprend Slate / Black).
    private fun pick(dark: Long, light: Long, black: Long, slate: Long = dark, sky: Long = slate): Color =
        Color(when (eff) { 1 -> light; 2 -> black; 3 -> slate; 4 -> sky; 5 -> slate; 6 -> black; 7 -> dark; else -> dark })
    private val TEAL: Map<String, Long> = mapOf(
        "text" to 0xFFF1F5F9L,
        "sub" to 0xFF94A3B8L,
        "accent" to 0xFF2DD4BFL,
        "accentSoft" to 0xFF99F6E4L,
        "focusBg" to 0xFFF1F5F9L,
        "focusText" to 0xFF0B1220L,
        "focusSub" to 0xFF475569L,
        "tile" to 0xE6162033L,
        "tileCur" to 0xFF115E59L,
        "panel" to 0xF50B1220L,
        "panel2" to 0xF50E1626L,
        "panel3" to 0xF5091020L,
        "header" to 0xB30B1220L,
        "headerBox" to 0xCC111A2BL,
        "bgBottom" to 0xFF0B1220L,
        "bgMid" to 0xEB0B1220L,
        "barFill" to 0xFF2DD4BFL,
        "selTint" to 0x332DD4BFL,
        "selLine" to 0x552DD4BFL,
        "sel" to 0xFF2DD4BFL,
        "cardBg" to 0xFF162033L,
        "iconBg" to 0xFF1A2639L,
        "desc" to 0xFFDCE4EEL,
        "time" to 0xFF5EEAD4L,
        "gold" to 0xFF99F6E4L,
        "goldSoft" to 0xFF7DD3C0L,
        "popup" to 0xF20E1626L,
        "cell" to 0xFF162033L,
        "cellLive" to 0xFF1B3340L,
        "chip" to 0xFF1A2639L,
        "guideBg" to 0xE00B1220L,
        "logoA" to 0xFF334155L,
        "logoB" to 0xFF1E293BL,
        "divider" to 0xFF1E2A3DL,
        "mvCell" to 0xFF0A101CL,
        "nowLine" to 0xFF2DD4BFL
    )
    private val AMBER: Map<String, Long> = mapOf(
        "text" to 0xFFF5F0E8L,
        "sub" to 0xFFA8A29EL,
        "accent" to 0xFFF5B544L,
        "accentSoft" to 0xFFFCD9A0L,
        "focusBg" to 0xFFF5F0E8L,
        "focusText" to 0xFF0D0D0DL,
        "focusSub" to 0xFF57534EL,
        "tile" to 0xE61A1714L,
        "tileCur" to 0xFF5A4318L,
        "panel" to 0xF50D0D0DL,
        "panel2" to 0xF5121110L,
        "panel3" to 0xF50A0A0AL,
        "header" to 0xCC0D0D0DL,
        "headerBox" to 0xCC1A1714L,
        "bgBottom" to 0xFF0D0D0DL,
        "bgMid" to 0xF00D0D0DL,
        "barFill" to 0xFFF5B544L,
        "selTint" to 0x33F5B544L,
        "selLine" to 0x55F5B544L,
        "sel" to 0xFFF5B544L,
        "cardBg" to 0xFF1A1714L,
        "iconBg" to 0xFF201C18L,
        "desc" to 0xFFE7E1D8L,
        "time" to 0xFFFCD38DL,
        "gold" to 0xFFFCD9A0L,
        "goldSoft" to 0xFFE8C88AL,
        "popup" to 0xF2121110L,
        "cell" to 0xFF1A1714L,
        "cellLive" to 0xFF2A2218L,
        "chip" to 0xFF201C18L,
        "guideBg" to 0xE60D0D0DL,
        "logoA" to 0xFF3A342DL,
        "logoB" to 0xFF24201BL,
        "divider" to 0xFF2A2520L,
        "mvCell" to 0xFF0A0A0AL,
        "nowLine" to 0xFFF5B544L
    )
    private val CONTRAST: Map<String, Long> = mapOf(
        // Très sombre (presque noir), texte blanc, sélections blanches pleines
        "text" to 0xFFF5F5F5L,
        "sub" to 0xFFA6A6A6L,
        "accent" to 0xFFFFFFFFL,
        "accentSoft" to 0xFFE0E0E0L,
        "lime" to 0xFFE6E6E6L,
        "gradTop" to 0xB3000000L,
        "gradMid" to 0x80000000L,
        "scrim" to 0xB3000000L,
        "focusBg" to 0xFFFFFFFFL,
        "focusText" to 0xFF000000L,
        "focusSub" to 0xFF4D4D4DL,
        "tile" to 0xE61A1A1AL,
        "tileCur" to 0xFF3A3A3AL,
        "panel" to 0xF5000000L,
        "panel2" to 0xF5080808L,
        "panel3" to 0xF5000000L,
        "header" to 0xE6000000L,
        "headerBox" to 0xCC141414L,
        "bgBottom" to 0xFF000000L,
        "bgMid" to 0xF2000000L,
        "barTrack" to 0x40FFFFFFL,
        "barFill" to 0xFFFFFFFFL,
        "selTint" to 0x33FFFFFFL,
        "selLine" to 0x66FFFFFFL,
        "sel" to 0xFFFFFFFFL,
        "cardBg" to 0xFF0F0F0FL,
        "iconBg" to 0xFF1A1A1AL,
        "desc" to 0xFFE6E6E6L,
        "time" to 0xFFFFFFFFL,
        "gold" to 0xFFFFFFFFL,
        "goldSoft" to 0xFFD9D9D9L,
        "popup" to 0xF20A0A0AL,
        "cell" to 0xFF121212L,
        "cellLive" to 0xFF262626L,
        "chip" to 0xFF161616L,
        "guideBg" to 0xF0000000L,
        "logoA" to 0xFF2A2A2AL,
        "logoB" to 0xFF1A1A1AL,
        "divider" to 0xFF2E2E2EL,
        "mvCell" to 0xFF000000L,
        "nowLine" to 0xFFFFFFFFL
    )
    // Neon (28/12) : noir, angles droits (Corners.kt), contours fins, sélection en bloc citron vert plein, texte noir.
    // Les logos restent transparents, toujours sur du noir : jamais de case ni de plaque derrière.
    private val NEON: Map<String, Long> = mapOf(
        "text" to 0xFFFFFFFFL,
        "sub" to 0xFFB4B8AEL,
        "accent" to 0xFFC6FF1AL,
        "accentSoft" to 0xFFE3FF8CL,
        "focusBg" to 0xFFC6FF1AL,
        "focusText" to 0xFF0A0F00L,
        "focusSub" to 0xFF2E3B00L,
        "tile" to 0xF0101010L,
        "tileCur" to 0xFF2A3300L,
        "panel" to 0xF7000000L,
        "panel2" to 0xF70A0A0AL,
        "panel3" to 0xF7050505L,
        "scrim" to 0x2E000000L,
        "header" to 0xFF000000L,
        "headerBox" to 0xFF141414L,
        "bgBottom" to 0xFF000000L,
        "bgMid" to 0xF2000000L,
        "gradTop" to 0x80000000L,
        "gradMid" to 0x4D000000L,
        "barTrack" to 0x4DFFFFFFL,
        "barFill" to 0xFFC6FF1AL,
        "selTint" to 0x38C6FF1AL,
        "selLine" to 0x80C6FF1AL,
        "sel" to 0xFFC6FF1AL,
        "cardBg" to 0xFF101010L,
        "iconBg" to 0xFF1A1A1AL,
        "desc" to 0xFFDEE2D8L,
        "time" to 0xFFC6FF1AL,
        "gold" to 0xFFE3FF8CL,
        "goldSoft" to 0xFFD2E89AL,
        "popup" to 0xF5080808L,
        "cell" to 0xFF0C0C0CL,
        "cellLive" to 0xFF2B2B2BL,
        "chip" to 0xFF161616L,
        "guideBg" to 0xE0000000L,
        "logoA" to 0xFF2A2A2AL,
        "logoB" to 0xFF161616L,
        "divider" to 0xFF3A3A3AL,
        "ovMid" to 0xE6000000L,
        "ovEnd" to 0xFF000000L,
        "ovTop" to 0xEE000000L,
        "mvCell" to 0xFF080808L,
        "lime" to 0xFFC6FF1AL,
        "nowLine" to 0xFFC6FF1AL
    )
    // Caravage (29/12) : le même noir que Neon, craie blanche (sélection), ocre (heures et avancement), rouge sur les boutons. Dessin : Craft.kt.
    private val ATELIER: Map<String, Long> = mapOf(
        "text" to 0xFFF8F5EFL,
        "sub" to 0xFFB9B5ACL,
        "accent" to 0xFFFDFBF6L,
        "accentSoft" to 0xFFF0CF8AL,
        "focusBg" to 0xFFFDFBF6L,
        "focusText" to 0xFF0C0A08L,
        "focusSub" to 0xFF4F4A42L,
        "tile" to 0xF0080808L,
        "tileCur" to 0xFF1C1A18L,
        "panel" to 0xF7000000L,
        "panel2" to 0xF7050505L,
        "panel3" to 0xF7030303L,
        "scrim" to 0x2E000000L,
        "header" to 0xFF000000L,
        "headerBox" to 0xFF0C0C0CL,
        "bgBottom" to 0xFF000000L,
        "bgMid" to 0xF2000000L,
        "gradTop" to 0x80000000L,
        "gradMid" to 0x4D000000L,
        "barTrack" to 0x4DFDFBF6L,
        "barFill" to 0xFFE0A83CL,
        "selTint" to 0x1FFDFBF6L,
        "selLine" to 0x66FDFBF6L,
        "sel" to 0xFFFDFBF6L,
        "cardBg" to 0xFF0A0A0AL,
        "iconBg" to 0xFF101010L,
        "desc" to 0xFFE4E0D8L,
        "time" to 0xFFE0A83CL,
        "gold" to 0xFFF0CF8AL,
        "goldSoft" to 0xFFD9BE8CL,
        "popup" to 0xF5030303L,
        "cell" to 0xFF050505L,
        "cellLive" to 0xFF14120FL,
        "chip" to 0xFF0C0C0CL,
        "guideBg" to 0xE0000000L,
        "logoA" to 0xFF1E1D1BL,
        "logoB" to 0xFF0E0E0DL,
        "divider" to 0xFF3A3834L,
        "ovMid" to 0xE6000000L,
        "ovEnd" to 0xFF000000L,
        "ovTop" to 0xEE000000L,
        "mvCell" to 0xFF050505L,
        "lime" to 0xFFE0A83CL,
        "nowLine" to 0xFFE0A83CL
    )
    // Aurora : presque noir violacé, sélection lavande, barres cyan.
    private val AURORA: Map<String, Long> = mapOf(
        "text" to 0xFFF3F1FAL,
        "sub" to 0xFFA49FB8L,
        "accent" to 0xFFC4B5FDL,
        "accentSoft" to 0xFFE2DBFFL,
        "focusBg" to 0xFFFFFFFFL,
        "focusText" to 0xFF120F1CL,
        "focusSub" to 0xFF524C66L,
        "tile" to 0xE61A1726L,
        "tileCur" to 0xFF2B2445L,
        "panel" to 0xF50C0B12L,
        "panel2" to 0xF5110F19L,
        "panel3" to 0xF509080EL,
        "header" to 0xCC0C0B12L,
        "headerBox" to 0xCC15131FL,
        "bgBottom" to 0xFF0C0B12L,
        "bgMid" to 0xF00C0B12L,
        "barFill" to 0xFF67D4F5L,
        "selTint" to 0x33C4B5FDL,
        "selLine" to 0x55C4B5FDL,
        "sel" to 0xFFC4B5FDL,
        "cardBg" to 0xFF17151FL,
        "iconBg" to 0xFF1E1B29L,
        "desc" to 0xFFE4E1EEL,
        "time" to 0xFFA5E8FAL,
        "gold" to 0xFFE2DBFFL,
        "goldSoft" to 0xFFCFC6F0L,
        "popup" to 0xF2110F19L,
        "cell" to 0xFF1A1726L,
        "cellLive" to 0xFF262039L,
        "chip" to 0xFF1E1B29L,
        "guideBg" to 0xE60C0B12L,
        "logoA" to 0xFF2E2A40L,
        "logoB" to 0xFF1E1B29L,
        "divider" to 0xFF262236L,
        "mvCell" to 0xFF09080EL,
        "nowLine" to 0xFF67D4F5L
    )
    private val INK = Color(0xFF14181D)
    private fun pk(name: String, dark: Long, light: Long, black: Long, slate: Long = dark, sky: Long = slate): Color =
        when (eff) {
            5 -> TEAL[name]?.let { Color(it) } ?: Color(slate)
            6 -> AMBER[name]?.let { Color(it) } ?: Color(black)
            7 -> CONTRAST[name]?.let { Color(it) } ?: Color(dark)
            14 -> NEON[name]?.let { Color(it) } ?: Color(black)
            15 -> ATELIER[name]?.let { Color(it) } ?: Color(black)
            10 -> AURORA[name]?.let { Color(it) } ?: Color(black)
            else -> pick(dark, light, black, slate, sky)
        }

    val text: Color get() = pk("text", 0xFFFFFFFF, 0xFF111827, 0xFFFFFFFF, 0xFFE6EAF0, 0xFFFFFFFF)
    val sub: Color get() = pk("sub", 0xFFB0B8C8, 0xFF6B7280, 0xFFA9ADB6, 0xFF9AA6B8, 0xFF9BA7BD)
    val accent: Color get() = pk("accent", 0xFF1EB6E8, 0xFF0B6FA8, 0xFF2CC4F0, 0xFF1EB6E8, 0xFF3DA9FC)
    val accentSoft: Color get() = pk("accentSoft", 0xFF9CC2F5, 0xFF2A6FB0, 0xFF8FCBF7)
    val focusBg: Color get() = pk("focusBg", 0xFFFFFFFF, 0xFF111827, 0xFFFFFFFF)
    val focusText: Color get() = pk("focusText", 0xFF14213D, 0xFFFFFFFF, 0xFF000000)
    val focusSub: Color get() = pk("focusSub", 0xFF45557A, 0xFFD1D5DB, 0xFF444444)
    val tile: Color get() = pk("tile", 0xE62A313E, 0xFFF0F2F5, 0xFF161616, 0xE61B2330, 0xE6101827)
    val tileCur: Color get() = pk("tileCur", 0xFF1F5FA6, 0xFFDCEBFA, 0xFF16406B)
    val panel: Color get() = pk("panel", 0xF5171717, 0xFFFFFFFF, 0xF0000000, 0xF5121820, 0xF50A0F1C)
    val panel2: Color get() = pk("panel2", 0xF5191919, 0xFFF4F5F7, 0xF00A0A0A, 0xF5141B24, 0xF50C1220)
    val panel3: Color get() = pk("panel3", 0xF5151515, 0xFFFAFAFB, 0xF0050505, 0xF50F151C, 0xF5080C16)
    val scrim: Color get() = pk("scrim", 0x80000000, 0x66FFFFFF, 0xB3000000)
    val header: Color get() = pk("header", 0xB3000000, 0xE6FFFFFF, 0xFF000000, 0xB30B1016, 0xB3030509)
    val headerBox: Color get() = pk("headerBox", 0xCC0C0C0C, 0xFFE6E9EE, 0xFF141414, 0xCC111822, 0xCC0B111D)
    val bgBottom: Color get() = pk("bgBottom", 0xFF0E1117, 0xFFFFFFFF, 0xFF000000, 0xFF0B1118, 0xFF05070D)
    val bgMid: Color get() = pk("bgMid", 0xEB0E1117, 0xEBFFFFFF, 0xF2000000, 0xEB0B1118, 0xEB05070D)
    val gradTop: Color get() = pk("gradTop", 0x99000000, 0x66FFFFFF, 0x99000000)
    val gradMid: Color get() = pk("gradMid", 0x55000000, 0x33FFFFFF, 0x66000000)
    val barTrack: Color get() = pk("barTrack", 0x33FFFFFF, 0x22000000, 0x33FFFFFF)
    val barFill: Color get() = pk("barFill", 0xFF3DDC97, 0xFFC08A1E, 0xFFE0B85A, 0xFF9B8CFF, 0xFF3DA9FC)
    val selTint: Color get() = pk("selTint", 0x333DDC97, 0x33C08A1E, 0x33E0B85A, 0x339B8CFF, 0x333DA9FC)
    val selLine: Color get() = pk("selLine", 0x553DDC97, 0x55C08A1E, 0x55E0B85A, 0x559B8CFF, 0x553DA9FC)
    val sel: Color get() = pk("sel", 0xFF3DDC97, 0xFFC08A1E, 0xFFE0B85A, 0xFF9B8CFF, 0xFF3DA9FC)
    val cardBg: Color get() = pk("cardBg", 0xFF1B2230, 0xFFEEF0F3, 0xFF121212, 0xFF17202B, 0xFF0E1522)
    val iconBg: Color get() = pk("iconBg", 0xFF1F2733, 0xFFEEF0F3, 0xFF1A1A1A, 0xFF1B2531, 0xFF131C2C)
    val desc: Color get() = pk("desc", 0xFFDDE2EA, 0xFF374151, 0xFFDDDDDD, 0xFFD3DAE5, 0xFFDCE6F5)
    val time: Color get() = pk("time", 0xFF8FCBF7, 0xFF0B6FA8, 0xFF8FCBF7, 0xFF8FCBF7, 0xFF7CC4FF)
    val gold: Color get() = pk("gold", 0xFFB8F2D6, 0xFF8A6100, 0xFFFFE9A8, 0xFFD3CCFF, 0xFFBFE0FF)
    val goldSoft: Color get() = pk("goldSoft", 0xFFA5E6C8, 0xFF9A7A20, 0xFFEFE6C8, 0xFFC0B8F2, 0xFFA9C8E6)
    val popup: Color get() = pk("popup", 0xF2151A24, 0xFFFFFFFF, 0xF00A0A0A, 0xF2111822, 0xF20A0F1C)
    val cell: Color get() = pk("cell", 0xFF262626, 0xFFF1F3F6, 0xFF141414, 0xFF1B2430, 0xFF131C2C)
    val cellLive: Color get() = pk("cellLive", 0xFF2F3B48, 0xFFDCEBFA, 0xFF1B2A3A, 0xFF263647, 0xFF1B2D4A)
    val chip: Color get() = pk("chip", 0xFF232A36, 0xFFEEF0F3, 0xFF161616, 0xFF1B2430, 0xFF131C2C)
    val guideBgP: Color get() = if (perf) guideBg.copy(alpha = 1f) else guideBg
    val headerP: Color get() = if (perf) header.copy(alpha = 1f) else header
    val guideBg: Color get() = pk("guideBg", 0xE0141414, 0xF5FFFFFF, 0xE6000000, 0xE0111821, 0xE0070B14)
    val logoA: Color get() = pk("logoA", 0xFF4B5568, 0xFFE1E5EB, 0xFF1C1C1C, 0xFF3D4A5E, 0xFF33425C)
    val logoB: Color get() = pk("logoB", 0xFF333B49, 0xFFCDD3DC, 0xFF101010, 0xFF2A3546, 0xFF222D40)
    val divider: Color get() = pk("divider", 0xFF2A3140, 0xFFDDE1E7, 0xFF2A2A2A, 0xFF263040, 0xFF1C2638)
    val ovMid: Color get() = pk("ovMid", 0xE6000000, 0xE6FFFFFF, 0xE6000000)
    val ovEnd: Color get() = pk("ovEnd", 0xF5000000, 0xF5FFFFFF, 0xFF000000)
    val ovTop: Color get() = pk("ovTop", 0xEE000000, 0xEEFFFFFF, 0xEE000000)
    val ovCtl: Color get() = pk("ovCtl", 0x66FFFFFF, 0x2214213D, 0x66FFFFFF)
    val mvCell: Color get() = pk("mvCell", 0xFF11151C, 0xFFF1F3F6, 0xFF0A0A0A, 0xFF0E141C, 0xFF0A101B)
    val lime: Color get() = pk("lime", 0xFFB5D334, 0xFF5E7A00, 0xFFB5D334)
    val nowLine: Color get() = pk("nowLine", 0xFF3DDC97, 0xFF0B6FA8, 0xFF8FCBF7, 0xFF9B8CFF, 0xFF7CC4FF)

    // Adapte une couleur de texte "sombre par défaut" au thème clair (utilisé par fcolor).
    fun mapNormal(c: Color, lt: Boolean = light): Color {
        if (!lt) return c
        return when (c) {
            Color.White, Color(0xDDFFFFFF) -> text
            Color(0xFFB0B8C8) -> sub
            Color(0xFF8FCBF7) -> time
            Color(0xFF1EB6E8) -> accent
            else -> c
        }
    }

    fun mapFocused(c: Color, lt: Boolean = light): Color {
        if (!lt) return c
        return when (c) {
            Color(0xFF14213D) -> Color.White
            Color(0xFF45557A) -> Color(0xFFC9D3E6)
            else -> c
        }
    }
}

// Écran qui reste sombre même avec le thème White.
@androidx.compose.runtime.Composable
fun AlwaysDark() {
    androidx.compose.runtime.remember { Th.enterHard(); true }
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { Th.leaveHard() } }
}

// Logo de chaîne dans le thème White : plaque sombre derrière (beaucoup de logos sont blancs). Rien dans les autres thèmes.
fun androidx.compose.ui.Modifier.logoPlate(): androidx.compose.ui.Modifier = if (!Th.white) this else drawBehind {
    val dx = 4.dp.toPx(); val dy = 3.dp.toPx()
    drawRoundRect(
        Color(0xFF2A3038), topLeft = androidx.compose.ui.geometry.Offset(-dx, -dy),
        size = androidx.compose.ui.geometry.Size(size.width + 2 * dx, size.height + 2 * dy),
        cornerRadius = cornerR(5.dp.toPx())
    )
}

// À appeler au début d'un écran ou d'une boîte qui doit rester sombre en thème clair.
@androidx.compose.runtime.Composable
fun DarkZone() {
    androidx.compose.runtime.remember { Th.enterDark(); true }
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { Th.leaveDark() } }
}


// Sigles gardés en capitales ; les mots de 3 lettres ou moins restent en capitales sauf ceux de la liste.
private val KEEP_UP = setOf("ESPN", "DAZN", "CNBC", "RTBF", "RTVE", "FHD", "UHD", "WWE", "NASA", "ARTE2", "MTV", "BBC", "CNN", "HBO", "NRJ")
private val SMALL_WORDS = setOf("SKY", "THE", "AND", "FOR", "ONE", "TWO", "NEW", "DE", "LA", "LE", "EL", "DU", "DES", "LOS", "DOS", "DAS", "UND", "RED", "FOX", "SUN", "HOT", "MAX", "KIX", "GOLD", "STAR")
private val WORD_RE = Regex("\\p{L}+")

// Un nom entièrement en capitales devient "Sky Cinema Hd" -> "Sky Cinema HD" ; un nom déjà en minuscules n'est pas touché.
// Chaque nom n'est converti qu'une fois, puis relu dans cette mémoire (un nom renommé = nouvelle entrée).
private val NICE_CACHE = java.util.concurrent.ConcurrentHashMap<String, String>()

fun niceName(s: String): String {
    NICE_CACHE[s]?.let { return it }
    if (NICE_CACHE.size > 20000) NICE_CACHE.clear()
    // Préfixe du fournisseur ("ES- ", "UK | "…) et étiquettes « (UK) (MAX) » retirés à l'affichage ; le nom d'origine n'est pas modifié.
    val b = bareName(s, NamePfx.set).trim().ifBlank { s }
    val r = if (!Th.niceNames || b.none { it.isLetter() } || b.any { it.isLowerCase() }) b else niceNameRaw(b)
    NICE_CACHE[s] = r
    return r
}

// Préfixes détectés dans la playlist (refaits quand la playlist change).
object NamePfx {
    @Volatile var set: Set<String> = emptySet()
    fun update(p: Set<String>) { if (p != set) { set = p; NICE_CACHE.clear(); Versions.reset() } }
}

private fun niceNameRaw(s: String): String {
    return WORD_RE.replace(s) { m ->
        val w = m.value
        val full = w.uppercase()
        val tag = full in setOf("HD", "SD", "FHD", "UHD", "TV", "UK", "FR", "ES", "PT", "DE", "BE", "US", "VOD", "RAW")
        when {
            full in KEEP_UP || tag -> full
            w.length <= 3 && full !in SMALL_WORDS -> full
            else -> full.substring(0, 1) + full.substring(1).lowercase()
        }
    }
}


// Ombre douce dans le coin en bas à gauche, derrière le logo de la chaîne :
// les logos clairs restent lisibles sur les vignettes blanches, presque invisible sur les vignettes sombres.
@androidx.compose.runtime.Composable
fun androidx.compose.foundation.layout.BoxScope.CornerShade() {
    // Dessinée sur toute la carte, mais le dégradé s'éteint avant les bords : aucune coupure visible.
    androidx.compose.foundation.layout.Box(
        androidx.compose.ui.Modifier.matchParentSize()
            // Dégradé préparé une seule fois par taille de carte (plus recalculé à chaque image du défilement).
            .drawWithCache {
                val r = minOf(size.width, size.height) * 0.95f
                val brush = androidx.compose.ui.graphics.Brush.radialGradient(
                    0f to androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.45f),
                    0.3f to androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.3f),
                    0.6f to androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.12f),
                    0.85f to androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.03f),
                    1f to androidx.compose.ui.graphics.Color.Transparent,
                    center = androidx.compose.ui.geometry.Offset(0f, size.height),
                    radius = r
                )
                onDrawBehind { drawRect(brush) }
            }
    )
}


// Effet "verre" aux couleurs du thème (cartes, puces de catégories) : fond en dégradé diagonal teinté de l'accent,
// fin liseré clair en dégradé. f = 0..1 (sélection) : le liseré clair s'efface quand le cadre d'accent apparaît.
fun androidx.compose.ui.Modifier.glass(shape: androidx.compose.ui.graphics.Shape, f: Float = 0f): androidx.compose.ui.Modifier =
    if (Th.atelier) this.cloth(false, true).pencilEdge(shape, 1f - f)
    else this.background(
        androidx.compose.ui.graphics.Brush.linearGradient(
            listOf(
                androidx.compose.ui.graphics.lerp(Th.cellLive, Th.sel, 0.10f).copy(alpha = 0.88f),
                Th.cell.copy(alpha = 0.92f)
            ),
            start = androidx.compose.ui.geometry.Offset.Zero, end = androidx.compose.ui.geometry.Offset.Infinite
        ),
        shape
    ).border(
        1.dp,
        androidx.compose.ui.graphics.Brush.linearGradient(
            listOf(
                Th.edge(0.30f * (1f - f)),
                Th.sel.copy(alpha = 0.16f * (1f - f)),
                Th.edge(0.04f * (1f - f))
            ),
            start = androidx.compose.ui.geometry.Offset.Zero, end = androidx.compose.ui.geometry.Offset.Infinite
        ),
        shape
    )


// Seulement le fin liseré clair du style "verre" (sans le dégradé du fond).
fun androidx.compose.ui.Modifier.glassEdge(shape: androidx.compose.ui.graphics.Shape, f: Float = 0f): androidx.compose.ui.Modifier =
    if (Th.tinted) this.border(1.dp, Color.White.copy(alpha = 0.26f * (1f - f)), shape)     // Neon : contour fin et net
    else if (Th.atelier) this.pencilEdge(shape, 1f - f)
    else this.border(
        1.dp,
        androidx.compose.ui.graphics.Brush.linearGradient(
            listOf(
                Th.edge(0.30f * (1f - f)),
                Th.sel.copy(alpha = 0.16f * (1f - f)),
                Th.edge(0.04f * (1f - f))
            ),
            start = androidx.compose.ui.geometry.Offset.Zero, end = androidx.compose.ui.geometry.Offset.Infinite
        ),
        shape
    )


// Fondus derrière la barre d'info, le mini lecteur et les listes latérales (Recent, lecteur d'un match) :
// longue pente douce, moins sombre, sans bord visible sur la vidéo.
// Fond des panneaux : plus plein que le guide, un sous-titre ou un logo de la vidéo ne passe plus sous les textes.
fun setBg(): Color = if (Th.atelier) Th.guideBg else Th.guideBg.copy(alpha = 0.96f)
// Panneau à droite (réglages, recherche, outils) : l'image se fond dans le panneau. Neon : seulement près du panneau.
fun sideVeil(bg: Color = Th.guideBg): androidx.compose.ui.graphics.Brush =
    if (Th.deep) androidx.compose.ui.graphics.Brush.horizontalGradient(0f to Color.Transparent, 0.66f to Color.Transparent, 0.88f to bg.copy(alpha = 0.4f), 1f to bg)
    else androidx.compose.ui.graphics.Brush.horizontalGradient(0f to Color.Transparent, 0.55f to bg.copy(alpha = 0.55f), 1f to bg)

object Fade {
    // Neon : un peu plus léger.
    private fun n(a: Int): Color = Th.night(if (Th.deep) a * 78 / 100 else a)
    private fun v() = arrayOf(
        0f to Color.Transparent, 0.18f to n(0x12), 0.38f to n(0x40),
        0.6f to n(0x85), 0.8f to n(0xBD), 1f to n(0xE0)
    )
    private fun s() = arrayOf(
        0f to n(209), 0.3f to n(184), 0.5f to n(133),
        0.68f to n(77), 0.84f to n(31), 1f to Color.Transparent
    )
    fun bottom(): androidx.compose.ui.graphics.Brush = androidx.compose.ui.graphics.Brush.verticalGradient(*v())
    fun left(): androidx.compose.ui.graphics.Brush = androidx.compose.ui.graphics.Brush.horizontalGradient(*s())
    fun right(): androidx.compose.ui.graphics.Brush = androidx.compose.ui.graphics.Brush.horizontalGradient(*s().map { (1f - it.first) to it.second }.reversed().toTypedArray())
}
