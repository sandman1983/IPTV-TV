package com.example.iptvtv

import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

// Choix des catégories d'une source : la même page au premier démarrage, après l'ajout d'une source et dans Settings > Sources.
// Tout est coché au départ. Rien n'est écrit avant « Done » (ou Retour) : un gros fournisseur a des milliers de chaînes.

// Ce qu'apporte une mise à jour : chaînes à masquer, catégories connues par source, et nouvelles catégories (« source|nom »).
class NewCats(val hide: List<Int>, val known: Map<String, List<String>>, val fresh: List<String>)

// « Hide new categories » : une catégorie jamais vue dans cette source reste masquée. Les noms connus sont gardés (et jamais retirés :
// une catégorie qui disparaît un jour puis revient n'est pas nouvelle). Renommée par le fournisseur : ses chaînes étaient visibles, elle le reste.
fun newCats(old: List<Channel>, new: List<Channel>, g: Cfg): NewCats {
    val del = g.deleted.toHashSet()
    fun gone(c: Channel) = c.id in del || g.ov[c.id]?.hidden == true
    val was = old.associateBy { it.id }
    val hide = ArrayList<Int>(); val fresh = ArrayList<String>()
    val known = HashMap(g.knownCats)
    for ((src, l) in new.groupBy { it.src }) {
        val by = l.groupBy { it.cat }
        val k = g.knownCats[src] ?: old.filter { it.src == src }.map { it.cat }.distinct().ifEmpty { null }
        if (k != null && src in g.hideNew) {
            val ks = k.toHashSet()
            for ((cat, chs) in by) if (cat !in ks && chs.none { c -> was[c.id]?.let { !gone(it) } == true }) {
                hide.addAll(chs.filter { !gone(it) }.map { it.id })
                fresh.add("$src|$cat")
            }
        }
        known[src] = (k.orEmpty() + by.keys).distinct()
    }
    return NewCats(hide, known, fresh)
}

// Choix terminé. off : catégories décochées ; seules celles qui changent sont touchées (une chaîne masquée à la main le reste).
fun pickCats(g: Cfg, mine: List<Channel>, src: String, off: Set<String>, hideNew: Boolean): Cfg {
    val ch = ArrayList<Channel>(); val hid = HashSet<Int>()
    for ((cat, l) in mine.groupBy { it.cat }) {
        val on = l.any { !it.hidden }
        if (on == (cat in off)) { ch.addAll(l); if (on) l.forEach { hid.add(it.id) } }
    }
    return g.copy(
        ov = if (ch.isEmpty()) g.ov else setOvMany(g.ov, ch) { it }.let { m -> val r = HashMap(m); for (c in ch) r[c.id] = (r[c.id] ?: Ov()).copy(hidden = c.id in hid); r },
        hideNew = if (hideNew) (g.hideNew + src).distinct() else g.hideNew - src,
        newCats = g.newCats.filter { !it.startsWith("$src|") }
    )
}

@Composable
fun CatPicker(s: Source, all: List<Channel>, cfg: Cfg, onCfg: (Cfg) -> Unit, onClose: () -> Unit) {
    val mine = remember(all, s.id) { all.filter { it.src == s.id || it.src == s.name } }
    val by = remember(mine) { mine.groupBy { it.cat } }
    var draft by remember { mutableStateOf<Set<String>?>(null) }
    val off = draft ?: remember(by) { by.filter { e -> e.value.all { it.hidden } }.keys }
    var hideNew by remember { mutableStateOf(s.id in cfg.hideNew) }
    var none by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val got by rememberUpdatedState(by.isNotEmpty())
    // Source ajoutée à l'instant : ses chaînes arrivent.
    LaunchedEffect(Unit) {
        delay(4000)
        while (!got && SyncState.busy) delay(200)
        delay(300)
        if (!got) failed = true
    }
    val kept = by.keys.count { it !in off }
    fun done() {
        if (by.isEmpty()) { onClose(); return }
        // Plus aucune chaîne dans toute l'app : refusé.
        if (kept == 0 && all.none { !it.hidden && it.cat !in by.keys } && all.none { !it.hidden && it.src != s.id && it.src != s.name }) { none = true; return }
        onCfg(pickCats(cfg, mine, s.id, off, hideNew))
        onClose()
    }
    val card = PSide("Tools", keepCard = true) { _ ->
        Column(Modifier.fillMaxWidth().padding(start = 6.dp, top = 8.dp)) {
            Text(s.name, color = Th.text, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (by.isNotEmpty()) {
                Text(tr("$kept of ${by.size} categories"), color = Th.sub, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
                Text(tr("${by.entries.sumOf { if (it.key in off) 0 else it.value.size }} channels"), color = Th.sub, fontSize = 13.sp, maxLines = 1)
            }
        }
    }
    CompositionLocalProvider(LocalSNav provides null, LocalPMem provides null, LocalEdgeScroll provides false, LocalGlide provides true) {
        // La liste n'est créée qu'une fois les chaînes là : la sélection se pose alors sur la première catégorie.
        key(by.isNotEmpty()) {
            PanelDialog(
                "Choose categories", { done() }, side = card, sideTools = true,
                actions = if (by.isEmpty()) null else ({
                    PButton("Done", { done() }, always = true)
                    PButton("Select all", { none = false; draft = emptySet() })
                    PButton("Unselect all", { draft = by.keys.toSet() })
                })
            ) {
                if (by.isEmpty()) item { PInfo(if (failed) "No channels found. Check the address and try again." else "Loading channels\u2026", failed) }
                else {
                    item { PInfo(if (none) "Keep at least one category." else "OK = keep or remove. To finish: Left, then Done.", none) }
                    item { PSwitch("Hide new categories", "Those your provider adds later", hideNew, { hideNew = !hideNew }) }
                    val l = by.keys.toList()
                    items(l.size, key = { "c|" + l[it] }) { i ->
                        val c = l[i]
                        val on = c !in off
                        val n = by[c]?.size ?: 0
                        PSwitch(own(c), "$n channel(s)" + (if ("${s.id}|$c" in cfg.newCats) " \u00b7 " + tr("New") else ""), on,
                            { none = false; draft = if (on) off + c else off - c }, autoFocus = i == 0)
                    }
                }
            }
        }
    }
}
