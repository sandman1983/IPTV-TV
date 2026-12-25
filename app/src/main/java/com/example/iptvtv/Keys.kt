package com.example.iptvtv

import android.content.Context
import android.view.KeyEvent as AKey
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.input.key.type

// Touches de la télécommande (Settings › Remote control), comme Sparkle / TiviMate / Kodi.
// Seulement en plein écran sur le direct, sans rien d'ouvert (pas de barre d'info, liste ni panneau) :
// ailleurs (guide, listes, réglages…) les touches gardent leur rôle de navigation.
// Touches verrouillées (jamais modifiables) : Retour, Accueil, OK simple, Haut / Bas (seul moyen de zapper sur la
// télécommande de la Shield, et l'appui maintenu sert au zapping rapide), chiffres (numéro de chaîne).
object KeyMap {
    // Un bouton : nom, codes Android, appui simple modifiable, appui long modifiable, actions par défaut (comportement actuel).
    data class Btn(val id: String, val label: String, val codes: List<Int>, val short: Boolean, val long: Boolean, val defShort: String, val defLong: String)

    val BTNS = listOf(
        Btn("ok", "OK", listOf(AKey.KEYCODE_DPAD_CENTER, AKey.KEYCODE_ENTER, AKey.KEYCODE_NUMPAD_ENTER), false, true, "", "list"),
        Btn("left", "Left", listOf(AKey.KEYCODE_DPAD_LEFT), true, false, "recent", ""),
        Btn("right", "Right", listOf(AKey.KEYCODE_DPAD_RIGHT), true, false, "none", ""),
        Btn("play", "Play / Pause", listOf(AKey.KEYCODE_MEDIA_PLAY_PAUSE, AKey.KEYCODE_MEDIA_PLAY, AKey.KEYCODE_MEDIA_PAUSE), true, true, "pause", "none"),
        Btn("rew", "Rewind ⏪", listOf(AKey.KEYCODE_MEDIA_REWIND), true, true, "seek_back", "seek_back_fast"),
        Btn("ff", "Fast forward ⏩", listOf(AKey.KEYCODE_MEDIA_FAST_FORWARD), true, true, "seek_fwd", "seek_fwd_fast"),
        Btn("info", "Info", listOf(AKey.KEYCODE_INFO), true, true, "info", "none"),
        Btn("menu", "Menu", listOf(AKey.KEYCODE_MENU), true, true, "info", "none"),
        Btn("bookmark", "Bookmark", listOf(AKey.KEYCODE_BOOKMARK), true, true, "none", "none"),
        Btn("chup", "Channel +", listOf(AKey.KEYCODE_CHANNEL_UP), true, true, "ch_up", "none"),
        Btn("chdown", "Channel −", listOf(AKey.KEYCODE_CHANNEL_DOWN), true, true, "ch_down", "none"),
        Btn("red", "Red", listOf(AKey.KEYCODE_PROG_RED), true, true, "none", "none"),
        Btn("green", "Green", listOf(AKey.KEYCODE_PROG_GREEN), true, true, "none", "none"),
        Btn("yellow", "Yellow", listOf(AKey.KEYCODE_PROG_YELLOW), true, true, "none", "none"),
        Btn("blue", "Blue", listOf(AKey.KEYCODE_PROG_BLUE), true, true, "none", "none")
    )
    // Touches jamais apprises (rôle fixe).
    val LOCKED = setOf(
        AKey.KEYCODE_BACK, AKey.KEYCODE_ESCAPE, AKey.KEYCODE_HOME, AKey.KEYCODE_DPAD_UP, AKey.KEYCODE_DPAD_DOWN,
        AKey.KEYCODE_VOLUME_UP, AKey.KEYCODE_VOLUME_DOWN, AKey.KEYCODE_VOLUME_MUTE, AKey.KEYCODE_POWER,
        AKey.KEYCODE_SEARCH, AKey.KEYCODE_VOICE_ASSIST
    ) + (AKey.KEYCODE_0..AKey.KEYCODE_9) + (AKey.KEYCODE_NUMPAD_0..AKey.KEYCODE_NUMPAD_9)

    // Actions possibles (nom affiché).
    val ACTIONS = listOf(
        "none" to "Not set",
        "ch_up" to "Channel up", "ch_down" to "Channel down", "last" to "Last channel", "recent" to "Recent channels",
        "list" to "Channel list", "guide" to "Guide", "mini" to "Mini player", "info" to "Program info",
        "seek_back" to "Seek back", "seek_fwd" to "Seek forward", "pause" to "Pause / Play",
        "tracks" to "Audio & subtitles", "adelay" to "Audio delay", "aspect" to "Aspect ratio", "fav" to "Toggle favorite",
        "sleep" to "Sleep timer"
    )
    fun actLabel(a: String): String = when (a) {
        "seek_back_fast" -> "Seek back (faster)"
        "seek_fwd_fast" -> "Seek forward (faster)"
        else -> ACTIONS.firstOrNull { it.first == a }?.second ?: "Not set"
    }

    private fun sp(c: Context) = c.getSharedPreferences("keymap", Context.MODE_PRIVATE)
    // Change -> les écrans qui affichent les réglages se mettent à jour.
    val rev = mutableStateOf(0)

    fun learned(c: Context): List<Int> = sp(c).getString("learned", "").orEmpty().split(',').mapNotNull { it.toIntOrNull() }
    fun learnedBtn(code: Int) = Btn("k$code", keyName(code), listOf(code), true, true, "none", "none")
    fun allBtns(c: Context): List<Btn> = BTNS + learned(c).filter { code -> BTNS.none { code in it.codes } }.map { learnedBtn(it) }
    fun addLearned(c: Context, code: Int): Boolean {
        if (code in LOCKED || BTNS.any { code in it.codes }) return false
        val l = learned(c)
        if (code !in l) sp(c).edit().putString("learned", (l + code).joinToString(",")).apply()
        rev.value++
        return true
    }
    fun removeLearned(c: Context, code: Int) {
        sp(c).edit().putString("learned", learned(c).filter { it != code }.joinToString(","))
            .remove("k$code").remove("k${code}_long").apply()
        rev.value++
    }
    fun keyName(code: Int): String = AKey.keyCodeToString(code).removePrefix("KEYCODE_").lowercase()
        .split('_').joinToString(" ") { it.replaceFirstChar { ch -> ch.uppercase() } }

    // "" = comportement par défaut (celui d'avant cette page).
    fun get(c: Context, id: String, long: Boolean): String = sp(c).getString(if (long) "${id}_long" else id, "").orEmpty()
    fun set(c: Context, id: String, long: Boolean, a: String, def: String) {
        sp(c).edit().apply { if (a == def) remove(if (long) "${id}_long" else id) else putString(if (long) "${id}_long" else id, a) }.apply()
        rev.value++
    }
    fun reset(c: Context) {
        val tj = sp(c).getInt("tsjump", 60)
        sp(c).edit().clear().putInt("tsjump", tj).apply()
        rev.value++
    }

    // Saut du décalage (timeshift) pour un appui sur ⏪ ⏩ ; maintenu : 5 fois plus.
    val TS_JUMPS = listOf(10, 30, 60, 120, 300, 600)
    fun tsLabel(s: Int) = if (s < 60) "$s s" else "${s / 60} min"
    fun tsJump(c: Context): Int = sp(c).getInt("tsjump", 60)
    fun setTsJump(c: Context, s: Int) { sp(c).edit().putInt("tsjump", s).apply(); rev.value++ }

    // --- Dans le lecteur ---
    private val held = HashMap<String, Boolean>()      // appui long déjà déclenché
    // Rend null si la touche garde son comportement par défaut (code d'avant), sinon true (touche prise ici).
    fun handle(c: Context, ev: androidx.compose.ui.input.key.KeyEvent, run: (String, Int) -> Unit, okShort: () -> Unit, okFired: BooleanArray): Boolean? {
        val code = ev.nativeKeyEvent.keyCode
        val b = allBtns(c).firstOrNull { code in it.codes } ?: return null
        val sA = if (b.short) get(c, b.id, false) else ""
        val lA = if (b.long) get(c, b.id, true) else ""
        if (sA.isEmpty() && lA.isEmpty() && !b.id.startsWith("k")) return null      // rien de changé : code d'origine
        val short = sA.ifEmpty { b.defShort }
        val long = lA.ifEmpty { b.defLong }
        if (b.id == "ok") {
            // OK : l'appui simple garde son rôle (barre d'info / mini lecteur) ; seul l'appui long change.
            return okLong(ev, okFired, okShort) { run(long, 0) }
        }
        val type = ev.type
        val rc = ev.nativeKeyEvent.repeatCount
        val hasLong = b.long && long != "none"
        if (!hasLong) {
            // Pas d'appui long : l'action part tout de suite (et se répète en maintenant pour l'avance / le recul).
            if (type == androidx.compose.ui.input.key.KeyEventType.KeyDown && (rc == 0 || short.startsWith("seek"))) run(short, rc)
            return true
        }
        when (type) {
            androidx.compose.ui.input.key.KeyEventType.KeyDown -> {
                if (rc == 0) held[b.id] = false
                else if (long.endsWith("_fast")) { held[b.id] = true; run(long.removeSuffix("_fast"), rc + 3) }
                else if (held[b.id] != true) { held[b.id] = true; run(long, 0) }
            }
            androidx.compose.ui.input.key.KeyEventType.KeyUp -> {
                if (held[b.id] != true) run(short, 0)
                held[b.id] = false
            }
            else -> {}
        }
        return true
    }
}
