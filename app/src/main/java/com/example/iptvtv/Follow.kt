package com.example.iptvtv

// Les enregistrements programmés suivent le guide : un programme avancé ou retardé (60 min au plus) est déplacé,
// au lieu d'être programmé une deuxième fois à sa nouvelle heure.
object Follow {
    private const val MAX = 60 * 60000L

    // id -> programme à suivre ; null : doublon (déjà programmé à la nouvelle heure).
    fun changes(recs: List<Rec>, lead: Long, now: Long, progs: (Int) -> List<Prog>): Map<String, Prog?> {
        val out = LinkedHashMap<String, Prog?>()
        val todo = recs.filter {
            it.kind == "rec" && it.state == "scheduled" && it.id == "${it.chId}_${it.start}_rec" && now < it.start - lead - 120_000L
        }
        for ((ch, l) in todo.groupBy { it.chId }) {
            val g = progs(ch)
            if (g.isEmpty()) continue
            val taken = HashSet<Long>()
            for (r in recs) if (r.kind == "rec" && r.chId == ch && r.id.startsWith("${ch}_")) r.id.removePrefix("${ch}_").substringBefore("_").toLongOrNull()?.let { taken.add(it) }
            for (r in l.sortedBy { it.start }) {
                val k = mkey(r.title)
                if (k.isEmpty()) continue
                val same = g.filter { kotlin.math.abs(it.start - r.start) <= MAX && it.stop > now && mkey(it.title) == k }
                val at = same.firstOrNull { it.start == r.start }
                if (at != null) { if (at.stop != r.stop) out[r.id] = at; continue }
                val p = same.minByOrNull { kotlin.math.abs(it.start - r.start) } ?: continue
                if (p.start !in taken) { taken.remove(r.start); taken.add(p.start); out[r.id] = p }
                else if (minOf(p.stop, r.stop) - maxOf(p.start, r.start) > (r.stop - r.start) / 2) out[r.id] = null
            }
        }
        return out
    }

    // Épisode retiré par l'utilisateur, puis déplacé par le guide : il reste retiré.
    fun skipped(skip: Set<String>, chId: Int, p: Prog, day: List<Prog>, title: String): Boolean {
        if (skip.isEmpty()) return false
        if ("${chId}_${p.start}_rec" in skip) return true
        val near = day.filter { mkey(it.title) == title }
        return skip.any { s ->
            val t = if (s.startsWith("${chId}_")) s.removePrefix("${chId}_").removeSuffix("_rec").toLongOrNull() else null
            t != null && kotlin.math.abs(t - p.start) <= MAX && near.none { it.start == t } &&
                near.minByOrNull { kotlin.math.abs(it.start - t) }?.start == p.start
        }
    }
}
