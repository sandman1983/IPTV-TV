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
val TXT_SH = androidx.compose.ui.text.TextStyle(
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

// Grande tuile flottante (liste "Zapping", bandeau d'info, mini lecteur) : même noir que les tuiles des listes,
// en un peu plus sombre (88 %), fin liseré "verre", coins arrondis. Utilisée quand le style "Zapping list" est choisi.
val BIG_TILE = Color(0xEB000000)   // 92 %
// Bandeau d'info et mini lecteur toujours dans la tuile flottante, quel que soit le style de la liste des chaînes.
val bigTileOn: Boolean get() = true
// Bandeau d'info et mini lecteur dans la tuile : même haut (8 dp), même rangée (vignette, numéro, textes),
// et même zone du bas (40 dp : conseils du bandeau / barre + heures du mini lecteur) -> rien ne bouge en passant de l'un à l'autre.
val TILE_BOTTOM = 40.dp
fun androidx.compose.ui.Modifier.bigTile(): androidx.compose.ui.Modifier {
    val sh = androidx.compose.foundation.shape.RoundedCornerShape(20.dp)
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

// Thèmes : 0 = sombre (par défaut), 1 = clair, 2 = noir (Original), 7 High Contrast, 9 Midnight, 11 Cinema, 12 Nebula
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
    // 4e présentation : liste "Zapping" compacte à gauche (carte fixe, programmes suivants dans la carte).
    // Réglage Display → "Selection shine" : petit éclat de verre sur les sélections (désactivé = anciens cadres).
    var shine by mutableStateOf(true)
    fun setShine(ctx: Context, on: Boolean) {
        shine = on
        ctx.getSharedPreferences("iptv_player", 0).edit().putBoolean("shine", on).apply()
    }
    var zap by mutableStateOf(false)
    fun setZap(ctx: Context, on: Boolean) {
        zap = on
        ctx.getSharedPreferences("iptv_player", 0).edit().putBoolean("zap", on).apply()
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
    fun enterDark() { zones++ }
    fun leaveDark() { if (zones > 0) zones-- }
    private val eff: Int get() = if (mode == 1 && zones > 0) 0 else mode

    val light: Boolean get() = eff == 1
    // Thème "High Contrast" : la sélection est un bloc blanc plein, texte noir.
    // Cinema (11) et Nebula (12) aussi : sélection pleine et claire (lisible par la luminosité, pas par la couleur).
    val solidFocus: Boolean get() = eff == 7 || eff == 11 || eff == 12
    // Couleur des noms de chaînes : l'accent du thème ; en High Contrast un bleu clair, pour les distinguer des programmes (blancs).
    val chanName: Color get() = if (eff == 7) Color(0xFF8CC8FF) else sel
    val black: Boolean get() = mode == 2

    fun load(ctx: Context) {
        // Mode performance, effet d'agrandissement de la liste et noms lisibles : réglages fixes (retirés de l'écran Display).
        perf = false
        upList = true // « List with thumbnails » retiré : toujours la liste simple
        strip = ctx.getSharedPreferences("iptv_player", 0).getBoolean("strip", false)
        zap = ctx.getSharedPreferences("iptv_player", 0).getBoolean("zap", false)
        shine = true  // toujours actif (le réglage a été retiré)
        guideCh = ctx.getSharedPreferences("iptv_player", 0).getInt("guidech", 0)
        niceNames = true
        listGrow = false
        mode = when (ctx.getSharedPreferences("iptv_player", 0).getString("theme", "black")) {
            // Deux thèmes : Original (ex-Black) et High Contrast. Les anciens choix (Dark, Midnight Teal…) reviennent à Original.
            "contrast" -> 7
            // Frost retiré : revient à Original.
            "cinema" -> 11
            "nebula" -> 12
            else -> 2
        }
    }

    fun set(ctx: Context, m: Int) {
        mode = m
        ctx.getSharedPreferences("iptv_player", 0).edit()
            .putString("theme", when (m) { 1 -> "light"; 2 -> "black"; 3 -> "slate"; 4 -> "sky"; 5 -> "teal"; 6 -> "amber"; 7 -> "contrast"; 9 -> "midnight"; 10 -> "aurora"; 11 -> "cinema"; 12 -> "nebula"; else -> "dark" }).apply()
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
    // Cinema : salle de cinéma le soir — brun très sombre et chaud, sélection ivoire pleine, champagne, rouge velours pour le direct.
    private val CINEMA: Map<String, Long> = mapOf(
        "text" to 0xFFF3EBDDL,
        "sub" to 0xFFA8978AL,
        "accent" to 0xFFE0C48AL,
        "accentSoft" to 0xFFEEDCB4L,
        "focusBg" to 0xFFF3EBDDL,
        "focusText" to 0xFF1A1210L,
        "focusSub" to 0xFF6B5A4CL,
        "tile" to 0xE61E1714L,
        "tileCur" to 0xFF3A2A22L,
        "panel" to 0xF5100C0AL,
        "panel2" to 0xF5150F0DL,
        "panel3" to 0xF50C0908L,
        "header" to 0xCC100C0AL,
        "headerBox" to 0xCC1A1411L,
        "bgBottom" to 0xFF100C0AL,
        "bgMid" to 0xF0100C0AL,
        "barFill" to 0xFFC9A86AL,
        "selTint" to 0x33E0C48AL,
        "selLine" to 0x55E0C48AL,
        "sel" to 0xFFE0C48AL,
        "cardBg" to 0xFF1A1411L,
        "iconBg" to 0xFF221A16L,
        "desc" to 0xFFE2D6C8L,
        "time" to 0xFFE0C48AL,
        "gold" to 0xFFF0DDB0L,
        "goldSoft" to 0xFFD9C49AL,
        "popup" to 0xF2150F0DL,
        "cell" to 0xFF1E1714L,
        "cellLive" to 0xFF2E211BL,
        "chip" to 0xFF221A16L,
        "guideBg" to 0xE6100C0AL,
        "logoA" to 0xFF3A2C26L,
        "logoB" to 0xFF241B17L,
        "divider" to 0xFF2E2420L,
        "mvCell" to 0xFF0C0908L,
        "nowLine" to 0xFFD9574FL
    )
    // Nebula : ciel profond violet-bleu, sélection blanc lavande pleine, aqua pour les barres et le direct.
    private val NEBULA: Map<String, Long> = mapOf(
        "text" to 0xFFEDEBFFL,
        "sub" to 0xFF9C96C9L,
        "accent" to 0xFF7FE3E0L,
        "accentSoft" to 0xFFBFF3F1L,
        "focusBg" to 0xFFF4F2FFL,
        "focusText" to 0xFF120E2EL,
        "focusSub" to 0xFF5B5480L,
        "tile" to 0xE61D1842L,
        "tileCur" to 0xFF2E2766L,
        "panel" to 0xF50F0C26L,
        "panel2" to 0xF5120E2EL,
        "panel3" to 0xF50B0920L,
        "header" to 0xCC0F0C26L,
        "headerBox" to 0xCC1A1540L,
        "bgBottom" to 0xFF0F0C26L,
        "bgMid" to 0xF00F0C26L,
        "barFill" to 0xFF7FE3E0L,
        "selTint" to 0x33BFB8FFL,
        "selLine" to 0x55BFB8FFL,
        "sel" to 0xFFBFB8FFL,
        "cardBg" to 0xFF1A1540L,
        "iconBg" to 0xFF211B4DL,
        "desc" to 0xFFD9D5F2L,
        "time" to 0xFF9FEAE7L,
        "gold" to 0xFFDCD8FFL,
        "goldSoft" to 0xFFC2BCEFL,
        "popup" to 0xF2120E2EL,
        "cell" to 0xFF1D1842L,
        "cellLive" to 0xFF2A2360L,
        "chip" to 0xFF211B4DL,
        "guideBg" to 0xE60F0C26L,
        "logoA" to 0xFF342C6BL,
        "logoB" to 0xFF221C4FL,
        "divider" to 0xFF2B2559L,
        "mvCell" to 0xFF0B0920L,
        "nowLine" to 0xFF7FE3E0L
    )
    // Midnight : bleu nuit, sélection azur, ambre pour l'heure / le direct (style Prime Video / Google TV).
    private val MIDNIGHT: Map<String, Long> = mapOf(
        "text" to 0xFFEEF3FBL,
        "sub" to 0xFF93A3BEL,
        "accent" to 0xFF5AB0FFL,
        "accentSoft" to 0xFFA9D3FFL,
        "focusBg" to 0xFFFFFFFFL,
        "focusText" to 0xFF07101EL,
        "focusSub" to 0xFF475569L,
        "tile" to 0xE612213BL,
        "tileCur" to 0xFF1E3A66L,
        "panel" to 0xF507101EL,
        "panel2" to 0xF50A1526L,
        "panel3" to 0xF5060D19L,
        "header" to 0xCC07101EL,
        "headerBox" to 0xCC0D1A31L,
        "bgBottom" to 0xFF07101EL,
        "bgMid" to 0xF007101EL,
        "barFill" to 0xFF5AB0FFL,
        "selTint" to 0x335AB0FFL,
        "selLine" to 0x555AB0FFL,
        "sel" to 0xFF5AB0FFL,
        "cardBg" to 0xFF0F1D35L,
        "iconBg" to 0xFF13233FL,
        "desc" to 0xFFDCE5F2L,
        "time" to 0xFF8CC8FFL,
        "gold" to 0xFFFFC46BL,
        "goldSoft" to 0xFFF2C890L,
        "popup" to 0xF20A1526L,
        "cell" to 0xFF12213BL,
        "cellLive" to 0xFF1A2F52L,
        "chip" to 0xFF13233FL,
        "guideBg" to 0xE607101EL,
        "logoA" to 0xFF2A3B5CL,
        "logoB" to 0xFF182A49L,
        "divider" to 0xFF1B2D4DL,
        "mvCell" to 0xFF050B16L,
        "nowLine" to 0xFFFFB547L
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
    private fun pk(name: String, dark: Long, light: Long, black: Long, slate: Long = dark, sky: Long = slate): Color =
        when (eff) {
            5 -> TEAL[name]?.let { Color(it) } ?: Color(slate)
            6 -> AMBER[name]?.let { Color(it) } ?: Color(black)
            7 -> CONTRAST[name]?.let { Color(it) } ?: Color(dark)
            11 -> CINEMA[name]?.let { Color(it) } ?: Color(black)
            12 -> NEBULA[name]?.let { Color(it) } ?: Color(black)
            9 -> MIDNIGHT[name]?.let { Color(it) } ?: Color(black)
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
    // Préfixe du fournisseur ("ES- ", "UK | "…) retiré à l'affichage ; le nom d'origine n'est pas modifié.
    val b = if (NamePfx.set.isEmpty()) s else stripPrefixes(s, NamePfx.set).ifBlank { s }
    val r = if (!Th.niceNames || b.none { it.isLetter() } || b.any { it.isLowerCase() }) b else niceNameRaw(b)
    NICE_CACHE[s] = r
    return r
}

// Préfixes détectés dans la playlist (refaits quand la playlist change).
object NamePfx {
    @Volatile var set: Set<String> = emptySet()
    fun update(p: Set<String>) { if (p != set) { set = p; NICE_CACHE.clear() } }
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
    this.background(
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
                androidx.compose.ui.graphics.Color.White.copy(alpha = 0.30f * (1f - f)),
                Th.sel.copy(alpha = 0.16f * (1f - f)),
                androidx.compose.ui.graphics.Color.White.copy(alpha = 0.04f * (1f - f))
            ),
            start = androidx.compose.ui.geometry.Offset.Zero, end = androidx.compose.ui.geometry.Offset.Infinite
        ),
        shape
    )


// Seulement le fin liseré clair du style "verre" (sans le dégradé du fond).
fun androidx.compose.ui.Modifier.glassEdge(shape: androidx.compose.ui.graphics.Shape, f: Float = 0f): androidx.compose.ui.Modifier =
    this.border(
        1.dp,
        androidx.compose.ui.graphics.Brush.linearGradient(
            listOf(
                androidx.compose.ui.graphics.Color.White.copy(alpha = 0.30f * (1f - f)),
                Th.sel.copy(alpha = 0.16f * (1f - f)),
                androidx.compose.ui.graphics.Color.White.copy(alpha = 0.04f * (1f - f))
            ),
            start = androidx.compose.ui.geometry.Offset.Zero, end = androidx.compose.ui.geometry.Offset.Infinite
        ),
        shape
    )
