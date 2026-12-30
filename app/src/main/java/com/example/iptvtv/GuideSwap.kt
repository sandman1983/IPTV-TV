package com.example.iptvtv

import android.content.Context
import org.json.JSONObject

// « Use for my channels » (menu d'un guide) : les chaînes visibles dont l'ID EPG est le même que dans ce guide,
// à la terminaison près (« TF1.ch » -> « TF1.fbs »), prennent l'ID de ce guide, toutes en une fois.
object GuideSwap {
    private val END = Regex("\\.[A-Za-z]{2,3}$")

    // « T18...fr » -> « t18 », « La 1 HD » -> « la 1 hd ». Les accents comptent peu, les numéros et « + » toujours.
    fun base(id: String): String = searchNorm(END.replace(id.trim(), "").trimEnd('.', ' '))

    // Chaîne -> nouvel ID. Les chaînes déjà sur ce guide, masquées ou « sans guide » par choix ne sont pas proposées ;
    // un nom porté par deux ID du guide non plus (on ne devine pas).
    fun find(all: List<Channel>, ids: Set<String>): List<Pair<Channel, String>> {
        val by = HashMap<String, String?>()
        for (x in ids) { val b = base(x); if (b.isNotEmpty()) by[b] = if (b in by) null else x }
        return all.mapNotNull { c ->
            if (c.hidden || c.epgId.isBlank() || c.epgId == NO_GUIDE || c.epgId in ids) null
            else by[base(c.epgId)]?.let { c to it }
        }
    }

    // Cochées au départ : le pays le plus fréquent de la liste. Même nom dans un autre pays (« Comedy.Central.uk ») : à cocher soi-même.
    fun ticked(l: List<Pair<Channel, String>>, country: (Channel) -> String): Set<Int> {
        val top = l.groupingBy { country(it.first) }.eachCount().maxByOrNull { it.value }?.key ?: return emptySet()
        return l.filter { country(it.first) == top }.map { it.first.id }.toSet()
    }

    fun apply(g: Cfg, l: List<Pair<Channel, String>>): Cfg =
        g.copy(ov = g.ov + l.associate { (c, id) -> c.id to (g.ov[c.id] ?: Ov()).copy(epg = id) })

    // ----- « Undo » : pour le dernier changement seulement. n° de chaîne -> (ID choisi avant, ID mis) -----
    fun before(g: Cfg, l: List<Pair<Channel, String>>): Map<Int, Pair<String, String>> =
        l.associate { (c, id) -> c.id to (g.ov[c.id]?.epg.orEmpty() to id) }

    // Une chaîne dont l'ID a encore changé depuis garde le nouveau.
    fun undo(g: Cfg, old: Map<Int, Pair<String, String>>): Cfg {
        val ov = HashMap(g.ov)
        for ((id, p) in old) ov[id]?.let { if (it.epg == p.second) ov[id] = it.copy(epg = p.first) }
        return g.copy(ov = ov)
    }

    private fun sp(c: Context) = c.getSharedPreferences("guideswap", 0)
    fun save(c: Context, guide: String, old: Map<Int, Pair<String, String>>) {
        val o = JSONObject()
        for ((id, p) in old) o.put(id.toString(), org.json.JSONArray().put(p.first).put(p.second))
        sp(c).edit().putString("u", guide).putString("o", o.toString()).apply()
    }
    fun load(c: Context, guide: String): Map<Int, Pair<String, String>> = try {
        if (sp(c).getString("u", "") != guide) emptyMap()
        else JSONObject(sp(c).getString("o", "{}")!!).let { o ->
            o.keys().asSequence().associate { k -> val a = o.getJSONArray(k); k.toInt() to (a.getString(0) to a.getString(1)) }
        }
    } catch (e: Exception) { emptyMap() }
    fun clear(c: Context) { sp(c).edit().clear().apply() }
}
