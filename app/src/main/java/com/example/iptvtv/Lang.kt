package com.example.iptvtv

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

// Langue de l'app : à la toute première ouverture, celle de l'appareil si l'app la connaît (sinon l'anglais) ; ensuite, seulement celle
// choisie dans Settings > Display. (« Automatic » retiré de la liste : il promettait plus que trois langues.)
// Le code garde partout les textes anglais (la mémoire de la sélection s'appuie dessus) : on traduit seulement à l'affichage.
// Un texte absent du dictionnaire reste en anglais.
object Lang {
    // Langues proposées, chacune écrite dans sa propre langue.
    val ALL = listOf("en" to "English", "fr" to "Français", "es" to "Español")
    var code by mutableStateOf("en")
        private set
    val loc: Locale get() = when (code) { "fr" -> Locale.FRENCH; "es" -> Locale("es", "ES"); else -> Locale.ENGLISH }

    fun load(c: Context) {
        val v = PlayerPrefs.str(c, "lang", "")
        if (v.isEmpty()) set(c, known(device())) else apply(v)
    }
    fun set(c: Context, v: String) {
        PlayerPrefs.sp(c).edit().putString("lang", v).apply()
        apply(v)
    }
    internal fun known(v: String): String = if (ALL.any { it.first == v }) v else "en"
    private fun apply(v: String) { code = known(v) }
    @Suppress("DEPRECATION")
    private fun device(): String = try {
        val k = android.content.res.Resources.getSystem().configuration
        (if (android.os.Build.VERSION.SDK_INT >= 24) k.locales[0] else k.locale).language
    } catch (e: Exception) { "en" }

    private val fr by lazy { LangDict(LANG_FR + "\n" + LANG_FR2) }
    private val es by lazy { LangDict(LANG_ES + "\n" + LANG_ES2) }
    internal fun dict(): LangDict? = when (code) { "fr" -> fr; "es" -> es; else -> null }
}

// Texte de l'utilisateur ou du fournisseur (nom de chaîne, de catégorie…) : affiché tel quel, jamais traduit
// (une chaîne « Blue » ou une catégorie « Series » garde son nom). Marque invisible, retirée par tr().
private const val OWN = '\u2060'
private const val OWN_END = '\u2061'
fun own(s: String): String = if (s.isEmpty()) s else "$OWN$s$OWN_END"

fun tr(s: String): String {
    if (s.isEmpty()) return s
    if (s.indexOf(OWN) < 0) return Lang.dict()?.get(s) ?: s
    // Les morceaux protégés sont mis de côté pendant la traduction du reste, puis remis à leur place.
    val kept = ArrayList<String>()
    val sb = StringBuilder()
    var i = 0
    while (i < s.length) {
        val e = if (s[i] == OWN) s.indexOf(OWN_END, i) else -1
        if (e > 0) { sb.append('\uE000' + kept.size); kept.add(s.substring(i + 1, e)); i = e + 1 }
        else { sb.append(s[i]); i++ }
    }
    val t = sb.toString()
    if (t.length == 1) return kept[0]
    val r = Lang.dict()?.get(t) ?: t
    val out = StringBuilder()
    for (c in r) { val k = c - '\uE000'; if (k in kept.indices) out.append(kept[k]) else out.append(c) }
    return out.toString()
}

// Colonne de gauche d'un panneau : version courte (« … (nav) » dans le dictionnaire) si le nom complet est trop long.
fun trNav(s: String): String {
    return Lang.dict()?.short(s) ?: tr(s)
}

// Nom de catégorie à l'affichage : seule « ★ Favorites », créée par l'app, se traduit ; les autres gardent leur nom.
fun catName(c: String): String = if (c == Favs.CAT) tr(c) else c
// « Next 14:30 · … » : le programme d'après (et non le bouton « Next »).
fun nextWord(): String = if (Lang.code == "en") "Next" else tr("Up next")

// Dictionnaire : une ligne « anglais => traduction ». Parties variables : {n} un nombre, {} un texte gardé tel quel, {t} un texte
// traduit à son tour. À droite, {} les reprend dans l'ordre (ou {1}, {2}… pour en changer).
class LangDict(src: String) {
    private class Rule(val rx: Regex, val kinds: List<Boolean>, val out: String, val weight: Int)
    private val exact = HashMap<String, String>()
    private val rules = ArrayList<Rule>()
    private val seen = ConcurrentHashMap<String, String>()

    init {
        val hole = Regex("\\{[nt]?\\}")
        for (l in src.lineSequence()) {
            val k = l.indexOf(" => ")
            if (k <= 0 || l.startsWith("#")) continue
            val en = l.substring(0, k).trimStart()
            // Français : espace insécable devant : ? ! (l'espagnol n'en met pas).
            val to = l.substring(k + 4).trimEnd().replace(" :", "\u00A0:").replace(" ?", "\u00A0?").replace(" !", "\u00A0!")
            if (!hole.containsMatchIn(en)) { exact[en] = to; continue }
            val sb = StringBuilder(); val kinds = ArrayList<Boolean>(); var p = 0
            for (m in hole.findAll(en)) {
                sb.append(Regex.escape(en.substring(p, m.range.first)))
                sb.append(if (m.value == "{n}") "(\\d+)" else "((?:(?! · ).)+?)")
                kinds.add(m.value == "{t}")
                p = m.range.last + 1
            }
            sb.append(Regex.escape(en.substring(p)))
            rules.add(Rule(Regex(sb.toString(), RegexOption.DOT_MATCHES_ALL), kinds, to, hole.replace(en, "").length))
        }
        // La règle la plus précise d'abord (« Every channel of {} » avant « Every {t} »).
        rules.sortByDescending { it.weight }
    }

    fun has(s: String): Boolean = find(s) != null
    fun short(s: String): String? = exact["$s (nav)"]

    fun get(s: String): String {
        seen[s]?.let { return it }
        val r = find(s) ?: s
        if (seen.size > 1500) seen.clear()
        seen[s] = r
        return r
    }

    private fun find(s: String): String? {
        exact[s]?.let { return it }
        for (r in rules) {
            val m = r.rx.matchEntire(s) ?: continue
            val v = m.groupValues.drop(1).mapIndexed { i, x -> if (r.kinds[i]) find(x) ?: x else x }
            val sb = StringBuilder(); var i = 0; var n = 0
            while (i < r.out.length) {
                val c = r.out[i]
                if (c == '{' && i + 1 < r.out.length) {
                    if (r.out[i + 1] == '}') { sb.append(v.getOrElse(n++) { "" }); i += 2; continue }
                    if (i + 2 < r.out.length && r.out[i + 2] == '}' && r.out[i + 1].isDigit()) { sb.append(v.getOrElse(r.out[i + 1] - '1') { "" }); i += 3; continue }
                }
                sb.append(c); i++
            }
            return sb.toString()
        }
        // « A · B · C » : chaque partie séparément.
        if (s.contains(" · ")) {
            var hit = false
            val l = s.split(" · ").map { x -> find(x)?.also { hit = true } ?: x }
            if (hit) return l.joinToString(" · ")
        }
        return null
    }
}
