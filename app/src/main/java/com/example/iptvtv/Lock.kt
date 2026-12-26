package com.example.iptvtv

import android.content.Context
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.delay

// Contrôle parental : un code à 4 chiffres, demandé seulement pour ce qu'on a verrouillé (catégories de chaînes, de films,
// de séries, et les réglages). Le contenu verrouillé est retiré des listes à la source : aucun écran ne peut le montrer.
// Après le bon code, tout reste ouvert jusqu'à ce qu'on quitte l'app (ou que l'appareil se mette en veille).
// Le code n'est jamais écrit tel quel, et ne part pas dans les sauvegardes (code oublié : effacer les données, restaurer).
object Lock {
    const val TAG = '\uF6C3'        // devant le nom d'une catégorie verrouillée, dans les listes de catégories
    var on by mutableStateOf(false); private set
    var sets by mutableStateOf(true); private set      // les réglages aussi
    var open by mutableStateOf(false); private set
    var tick by mutableStateOf(0); private set         // change à chaque reverrouillage
    var away = false                                   // un sélecteur de fichiers de l'app est ouvert : on ne reverrouille pas
    var film = false                                   // le film en cours vient d'une catégorie verrouillée
    // Catégories de chaînes verrouillées à montrer avec un cadenas : nom et pays.
    var names by mutableStateOf<List<Pair<String, String>>>(emptyList())

    val need: Boolean get() = on && !open
    val needSet: Boolean get() = on && sets && !open

    class Ask(val mode: String, val cancel: () -> Unit, val ok: () -> Unit)
    var ask by mutableStateOf<Ask?>(null); private set
    var tries = 0
    var until = 0L

    private fun sp(c: Context) = c.getSharedPreferences("lock", 0)
    fun load(c: Context) {
        val p = sp(c)
        on = p.getString("h", "").orEmpty().isNotEmpty()
        sets = p.getBoolean("sets", true)
    }
    private fun hash(salt: String, code: String): String =
        java.security.MessageDigest.getInstance("SHA-256").digest("$salt:$code".toByteArray()).joinToString("") { "%02x".format(it.toInt() and 0xFF) }
    fun check(c: Context, code: String): Boolean = hash(sp(c).getString("s", "").orEmpty(), code) == sp(c).getString("h", "")
    fun save(c: Context, code: String) {
        val salt = java.util.UUID.randomUUID().toString()
        sp(c).edit().putString("s", salt).putString("h", hash(salt, code)).apply()
        on = true; open = true
    }
    fun off(c: Context) { sp(c).edit().remove("s").remove("h").apply(); on = false; open = false }
    fun setSets(c: Context, v: Boolean) { sets = v; sp(c).edit().putBoolean("sets", v).apply() }

    // Demande le code s'il le faut, puis continue.
    fun gate(need: Boolean, cancel: () -> Unit = {}, ok: () -> Unit) { if (need) ask = Ask("open", cancel, ok) else ok() }
    // Choisir un code (première fois, ou en changer).
    fun create(ok: () -> Unit) { ask = Ask("new", {}, ok) }
    fun cancel() { val a = ask; ask = null; a?.cancel?.invoke() }
    fun done() { val a = ask; ask = null; open = true; tries = 0; a?.ok?.invoke() }
    fun close() { if (!on) return; cancel(); open = false; tick++ }

    // Catégories verrouillées de ce pays, à la suite des autres (celles déjà ouvertes n'y sont plus).
    fun tags(country: String, shown: Collection<String>): List<String> =
        names.filter { (n, co) -> (country.isEmpty() || co == country) && n !in shown }.map { TAG + it.first }
}

fun isLocked(c: String) = c.isNotEmpty() && c[0] == Lock.TAG

// Cadenas fermé, au trait comme les autres icônes.
@Composable
fun LockIcon(col: Color, modifier: Modifier = Modifier) {
    androidx.compose.foundation.Canvas(modifier) {
        val w = size.minDimension
        val sw = w * 0.11f
        val x0 = (size.width - w) / 2f
        drawRoundRect(col, Offset(x0 + w * 0.14f, w * 0.45f), Size(w * 0.72f, w * 0.5f), CornerRadius(w * 0.1f))
        drawArc(col, 180f, 180f, false, Offset(x0 + w * 0.28f, w * 0.06f), Size(w * 0.44f, w * 0.52f), style = Stroke(sw))
        drawLine(col, Offset(x0 + w * 0.28f, w * 0.32f), Offset(x0 + w * 0.28f, w * 0.48f), sw)
        drawLine(col, Offset(x0 + w * 0.72f, w * 0.32f), Offset(x0 + w * 0.72f, w * 0.48f), sw)
    }
}

// Écran de réglage (modifier une catégorie…) : le code d'abord, si les réglages sont verrouillés.
@Composable
fun LockGate(onCancel: () -> Unit, content: @Composable () -> Unit) {
    var ok by remember(Lock.tick) { mutableStateOf(!Lock.needSet) }
    if (ok) content()
    else LaunchedEffect(Lock.tick) { Lock.gate(true, onCancel) { ok = true } }
}

// Fenêtre du code, par-dessus tout le reste.
@Composable
fun PinHost() {
    val a = Lock.ask ?: return
    key(a) {
        DarkZone()
        Dialog(onDismissRequest = { Lock.cancel() }, properties = DialogProperties(usePlatformDefaultWidth = false)) { PinPad(a) }
    }
}

@Composable
private fun PinPad(a: Lock.Ask) {
    val ctx = LocalContext.current
    var code by remember { mutableStateOf("") }
    var first by remember { mutableStateOf("") }       // nouveau code : la première saisie
    var msg by remember { mutableStateOf("") }
    var wait by remember { mutableStateOf(((Lock.until - System.currentTimeMillis()) / 1000L).toInt().coerceAtLeast(0)) }
    val shake = remember { Animatable(0f) }
    val start = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        for (k in 0 until 6) { delay(60); try { start.requestFocus(); break } catch (e: Exception) { } }
    }
    // Trop d'essais : une pause, pour qu'on ne puisse pas essayer tous les codes.
    LaunchedEffect(wait > 0) {
        while (wait > 0) { delay(1000); wait = ((Lock.until - System.currentTimeMillis() + 999L) / 1000L).toInt().coerceAtLeast(0) }
    }
    fun type(d: Int) { if (wait == 0 && code.length < 4) { msg = ""; code += d } }
    fun erase() { code = code.dropLast(1) }
    LaunchedEffect(code) {
        if (code.length < 4) return@LaunchedEffect
        delay(160)      // le quatrième point a le temps de se voir
        if (a.mode == "new") {
            if (first.isEmpty()) { first = code; code = ""; return@LaunchedEffect }
            if (first == code) { Lock.save(ctx, code); Lock.done(); return@LaunchedEffect }
            first = ""; msg = "The two codes are different. Start again."
        } else {
            if (Lock.check(ctx, code)) { Lock.done(); return@LaunchedEffect }
            Lock.tries++
            if (Lock.tries >= 5) { Lock.tries = 0; Lock.until = System.currentTimeMillis() + 30_000L; wait = 30 }
            msg = "Wrong code"
        }
        for (x in listOf(-12f, 12f, -8f, 8f, 0f)) shake.animateTo(x, tween(45))
        code = ""
    }
    Box(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.55f)).onPreviewKeyEvent { e ->
            // Ouvert par un appui long : tant que OK n'est pas relâché, il n'écrit pas de chiffre.
            if (holdGuard(e)) return@onPreviewKeyEvent true
            // Télécommande ou clavier avec des chiffres : ils marchent aussi.
            val k = e.nativeKeyEvent.keyCode
            val d = if (k in 7..16) k - 7 else if (k in 144..153) k - 144 else -1
            if (d >= 0) { if (e.type == KeyEventType.KeyDown && e.nativeKeyEvent.repeatCount == 0) type(d); true }
            else if (k == android.view.KeyEvent.KEYCODE_DEL) { if (e.type == KeyEventType.KeyDown) erase(); true }
            else false
        },
        contentAlignment = Alignment.Center
    ) {
        Column(
            Modifier.width(280.dp).clip(RoundedCornerShape(16.dp)).background(BIG_TILE).border(1.dp, Th.selLine, RoundedCornerShape(16.dp)).padding(horizontal = 18.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            LockIcon(Th.sel, Modifier.size(20.dp))
            Text(
                tr(if (a.mode != "new") "Enter the code" else if (first.isEmpty()) "Choose a 4-digit code" else "Type it again"),
                color = Th.text, fontSize = 17.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 6.dp)
            )
            Row(Modifier.padding(top = 12.dp).graphicsLayer { translationX = shake.value.dp.toPx() }, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                for (i in 0 until 4) Box(
                    Modifier.size(12.dp).clip(CircleShape).background(if (i < code.length) Th.sel else Color.Transparent)
                        .border(1.5.dp, if (i < code.length) Th.sel else Th.sub, CircleShape)
                )
            }
            Box(Modifier.height(34.dp), contentAlignment = Alignment.Center) {
                val t = if (wait > 0) "Too many tries. Wait $wait s." else msg
                if (t.isNotEmpty()) Text(tr(t), color = Th.text, fontSize = 13.sp, lineHeight = 15.sp, textAlign = TextAlign.Center, maxLines = 2)
            }
            for (r in listOf(listOf(1, 2, 3), listOf(4, 5, 6), listOf(7, 8, 9), listOf(-1, 0, -2))) Row(
                Modifier.padding(vertical = 3.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                for (n in r) when (n) {
                    -1 -> Spacer(Modifier.size(64.dp, 42.dp))
                    -2 -> PinKey("", null) { erase() }
                    else -> PinKey(n.toString(), if (n == 1) start else null) { type(n) }
                }
            }
        }
    }
}

@Composable
private fun PinKey(label: String, req: FocusRequester?, onClick: () -> Unit) {
    var f by remember { mutableStateOf(false) }
    val sh = RoundedCornerShape(10.dp)
    Box(
        Modifier.size(64.dp, 42.dp)
            .then(if (req != null) Modifier.focusRequester(req) else Modifier)
            .onFocusChanged { f = it.isFocused }
            .clip(sh)
            .background(if (f) (if (Th.solidFocus) Th.focusBg else Th.text.copy(alpha = 0.14f)) else Th.text.copy(alpha = 0.05f))
            .then(if (f) Modifier.glassFrame(sh, width = 2.dp) else Modifier)
            .clickable { onClick() },
        contentAlignment = Alignment.Center
    ) {
        val ink = if (f && Th.solidFocus) Th.focusText else Th.text
        // Sans chiffre : effacer (touche en forme de flèche vers la gauche, avec une croix).
        if (label.isEmpty()) androidx.compose.foundation.Canvas(Modifier.size(24.dp, 16.dp)) {
            val w = size.width; val h = size.height; val sw = 1.7.dp.toPx()
            val p = androidx.compose.ui.graphics.Path().apply { moveTo(w * 0.32f, sw); lineTo(w - sw, sw); lineTo(w - sw, h - sw); lineTo(w * 0.32f, h - sw); lineTo(sw, h / 2f); close() }
            drawPath(p, ink, style = Stroke(sw))
            drawLine(ink, Offset(w * 0.5f, h * 0.34f), Offset(w * 0.74f, h * 0.66f), sw); drawLine(ink, Offset(w * 0.74f, h * 0.34f), Offset(w * 0.5f, h * 0.66f), sw)
        }
        else Text(label, color = ink, fontSize = 18.sp, fontWeight = if (f) FontWeight.Bold else FontWeight.Medium)
    }
}
