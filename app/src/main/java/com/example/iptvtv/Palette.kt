package com.example.iptvtv

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// Réglages › Affichage › Couleurs : quelques couleurs au choix pour chaque thème, gardées thème par thème.
// Toutes sont vérifiées par les tests (textes et cadres restent lisibles) : aucun mélange ne peut rendre l'app illisible.
// La première de chaque ligne est celle d'origine : tant qu'on n'y touche pas, le thème ne change pas d'un point.
class Drop(val name: String, val c: Color, val mid: Color = c, val low: Color = c)
class Slot(val key: String, val title: String, val drops: List<Drop>)

object Palette {
    private fun d(n: String, c: Long) = Drop(n, Color(c))
    private fun cl(n: String, a: Long, b: Long, c: Long) = Drop(n, Color(a), Color(b), Color(c))
    val CLOTH = Slot("cloth", "Cloth (selected button)", listOf(
        cl("Red", 0xFFB5301F, 0xFF82190F, 0xFF4C0C08), cl("Night blue", 0xFF2F5C8C, 0xFF1D3F66, 0xFF0F2440), cl("Olive", 0xFF5F6A28, 0xFF434C18, 0xFF262C0C),
        cl("Plum", 0xFF7A3A66, 0xFF562446, 0xFF321228), cl("Earth", 0xFF845429, 0xFF5E391A, 0xFF38200D)))
    val CHALK = Slot("chalk", "Chalk (selection frame)", listOf(d("Ivory", 0xFFFBF1DA), d("Pure white", 0xFFFFFFFF), d("Ochre", 0xFFEDBE58), d("Sky", 0xFFA9D4F0), d("Mint", 0xFFB4E6C4)))
    val BARS = Slot("bars", "Bars and times", listOf(d("Ochre", 0xFFE0A83C), d("Ivory", 0xFFF6EAD0), d("Terracotta", 0xFFE58A62), d("Sky", 0xFF86BFE6), d("Leaf", 0xFF9CC46A)))
    val ACCENT = Slot("accent", "Accent (selections, bars)", listOf(d("Golden", 0xFFE0B85A), d("Sky", 0xFF7CC4F5), d("Mint", 0xFF6FDDB0), d("Coral", 0xFFFF9A7B), d("Lavender", 0xFFC4B5FD), d("Silver", 0xFFD5DAE2)))
    val BACK = Slot("back", "Background", listOf(d("Black", 0xFF000000), d("Night blue", 0xFF0A1730), d("Graphite", 0xFF1A1D21), d("Forest", 0xFF0A1F18), d("Plum", 0xFF1F0E22)))
    val GLOW = Slot("glow", "Neon colour", listOf(d("Lime", 0xFFC6FF1A), d("Cyan", 0xFF2CF0FF), d("Pink", 0xFFFF7AD0), d("Orange", 0xFFFFA62B), d("Violet", 0xFFBFA2FF)))

    fun slots(mode: Int): List<Slot> = when (mode) { 2 -> listOf(ACCENT, BACK); 14 -> listOf(GLOW); 15 -> listOf(CLOTH, CHALK, BARS); else -> emptyList() }

    // « thème.ligne » -> numéro de la couleur ; absent = d'origine.
    var picks by mutableStateOf(emptyMap<String, Int>())
    fun at(mode: Int, s: Slot): Int = (picks["$mode.${s.key}"] ?: 0).coerceIn(0, s.drops.size - 1)
    fun put(mode: Int, s: Slot, i: Int) { picks = if (i == 0) picks - "$mode.${s.key}" else picks + ("$mode.${s.key}" to i) }
    fun reset(mode: Int) { picks = picks.filterKeys { !it.startsWith("$mode.") } }
    private fun drop(mode: Int, s: Slot): Drop? { val i = if (picks.isEmpty()) 0 else at(mode, s); return if (i == 0) null else s.drops[i] }

    fun load(ctx: Context) {
        picks = ctx.getSharedPreferences("iptv_player", 0).getString("colours", "").orEmpty().split(',').mapNotNull { x ->
            val k = x.substringBefore('=', ""); val v = x.substringAfter('=', "").toIntOrNull()
            if (k.isEmpty() || v == null) null else k to v
        }.toMap()
    }
    fun save(ctx: Context) {
        ctx.getSharedPreferences("iptv_player", 0).edit().putString("colours", picks.entries.joinToString(",") { "${it.key}=${it.value}" }).apply()
    }

    val cloth: Drop get() = drop(15, CLOTH) ?: CLOTH.drops[0]
    // Fond choisi dans Original : ajouté aux voiles et aux tuiles posés sur la vidéo.
    fun tint(mode: Int): Color? = if (mode == 2) drop(2, BACK)?.c else null
    // Couleur vive choisie (logo de l'ouverture) ; null : celle d'origine.
    fun own(mode: Int): Color? = when (mode) { 2 -> drop(2, ACCENT)?.c; 14 -> drop(14, GLOW)?.c; 15 -> drop(15, CHALK)?.c; else -> null }

    private fun Color.like(o: Color) = copy(alpha = o.alpha)
    private fun plus(o: Color, t: Color) = Color((o.red + t.red).coerceAtMost(1f), (o.green + t.green).coerceAtMost(1f), (o.blue + t.blue).coerceAtMost(1f), o.alpha)
    private val BACKS = setOf("tile", "panel", "panel2", "panel3", "scrim", "header", "headerBox", "bgBottom", "bgMid", "gradTop", "gradMid", "cardBg", "iconBg", "popup",
        "cell", "cellLive", "chip", "guideBg", "logoA", "logoB", "divider", "ovMid", "ovEnd", "ovTop", "mvCell")

    // Couleur « name » du thème : celle d'origine (o), ou recalculée d'après les choix.
    fun over(mode: Int, name: String, o: Color): Color {
        if (picks.isEmpty()) return o
        return when (mode) {
            2 -> if (name in BACKS) drop(2, BACK)?.let { plus(o, it.c) } ?: o else drop(2, ACCENT)?.c?.let { a ->
                when (name) {
                    "sel", "barFill", "selTint", "selLine" -> a.like(o)
                    "gold" -> lerp(a, Color.White, 0.55f); "goldSoft" -> lerp(a, Color.White, 0.70f)
                    else -> o
                }
            } ?: o
            14 -> drop(14, GLOW)?.c?.let { a ->
                when (name) {
                    "accent", "focusBg", "barFill", "selTint", "selLine", "sel", "time", "lime", "nowLine" -> a.like(o)
                    "accentSoft", "gold" -> lerp(a, Color.White, 0.5f); "goldSoft" -> lerp(a, Color.White, 0.35f)
                    "focusSub" -> lerp(a, Color.Black, 0.78f); "tileCur" -> lerp(a, Color.Black, 0.80f)
                    "focusText" -> Color(0xFF0A0A0C)
                    else -> o
                }
            } ?: o
            15 -> when (name) {
                "accent", "focusBg", "sel", "selTint", "selLine", "barTrack" -> drop(15, CHALK)?.c?.like(o) ?: o
                "barFill", "time", "lime", "nowLine" -> drop(15, BARS)?.c?.like(o) ?: o
                "accentSoft", "gold", "goldSoft" -> drop(15, BARS)?.c?.let { lerp(it, Color.White, 0.45f) } ?: o
                else -> o
            }
            else -> o
        }
    }
}

// Une ligne de couleurs : Gauche / Droite change tout de suite (Gauche sur la première rend la main à la colonne des réglages).
@Composable
fun PColours(s: Slot, mode: Int, autoFocus: Boolean, onKeep: () -> Unit) {
    val at = Palette.at(mode, s)
    Box(Modifier.onPreviewKeyEvent { ev ->
        val left = ev.key == Key.DirectionLeft
        if (!left && ev.key != Key.DirectionRight) false
        else if (left && at == 0) false
        else {
            if (ev.type == KeyEventType.KeyDown) Palette.put(mode, s, (at + if (left) -1 else 1).coerceIn(0, s.drops.size - 1))
            true
        }
    }) {
        PItem(s.title, "", onKeep, autoFocus = autoFocus, subView = { f ->
            val ink = if (f && Th.solidFocus) Th.focusText else Th.text
            Row(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 2.dp)) {
                s.drops.forEachIndexed { i, d ->
                    val on = i == at
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        // Choisie : anneau autour (la forme, pas seulement la couleur).
                        Box(Modifier.size(34.dp).softEdge(roundOf(i + 3), if (on) ink else Color.Transparent, 2.dp), contentAlignment = Alignment.Center) {
                            Box(Modifier.size(23.dp).clip(roundOf(i)).background(Brush.linearGradient(listOf(d.c, d.mid, d.low))).softEdge(roundOf(i), ink.copy(alpha = 0.35f)))
                        }
                        Text(
                            tr(d.name), color = if (on) ink else ink.copy(alpha = 0.72f), fontSize = 10.sp, lineHeight = 12.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Normal,
                            maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 3.dp)
                        )
                    }
                }
            }
        })
    }
}
