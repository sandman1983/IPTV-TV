package com.example.iptvtv

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

// Chaînes favorites (comme TiviMate / Sky) : une catégorie virtuelle « ★ Favorites » en tête de chaque barre de catégories,
// dans l'ordre choisi par l'utilisateur. Les chaînes restent dans leurs vraies catégories ; rien n'est copié ni déplacé.
// Gardé sur l'appareil par identifiant de chaîne (le même que pour les noms et chaînes masquées) : survit aux mises à jour.
object Favs {
    const val CAT = "★ Favorites"
    var ids by mutableStateOf<List<Int>>(emptyList())
        private set
    private var loaded = false

    fun load(ctx: Context) {
        if (loaded) return
        loaded = true
        val s = ctx.getSharedPreferences("favs", 0).getString("ids", "").orEmpty()
        ids = s.split(',').mapNotNull { it.trim().toIntOrNull() }.distinct()
    }
    private fun save(ctx: Context) {
        ctx.getSharedPreferences("favs", 0).edit().putString("ids", ids.joinToString(",")).apply()
    }

    fun has(id: Int): Boolean = id in ids
    fun toggle(ctx: Context, id: Int) {
        load(ctx)
        ids = if (id in ids) ids - id else ids + id
        save(ctx)
    }
    // Ordre des favoris (Move up / Move down dans la fiche de la chaîne).
    fun move(ctx: Context, id: Int, dir: Int, within: List<Channel>) {
        load(ctx)
        // Seuls les favoris visibles dans la liste actuelle (pays choisi) comptent pour « un cran ».
        val vis = ids.filter { v -> within.any { it.id == v } }
        val i = vis.indexOf(id); val j = i + dir
        if (i < 0 || j !in vis.indices) return
        val other = vis[j]
        val l = ids.toMutableList()
        val a = l.indexOf(id); val b = l.indexOf(other)
        l[a] = other; l[b] = id
        ids = l
        save(ctx)
    }

    // Favoris présents dans une liste de chaînes (le pays choisi, ou tous les pays), dans l'ordre choisi.
    fun list(chans: List<Channel>): List<Channel> {
        if (ids.isEmpty()) return emptyList()
        val by = HashMap<Int, Channel>(chans.size * 2)
        for (c in chans) if (!c.hidden) by.putIfAbsent(c.id, c)
        return ids.mapNotNull { by[it] }
    }
    // Barre des catégories : « ★ Favorites » en premier, seulement s'il y a au moins un favori dans la liste.
    fun cats(chans: List<Channel>, base: List<String>): List<String> =
        if (ids.isNotEmpty() && chans.any { it.id in ids }) listOf(CAT) + base.filter { it != CAT } else base
    // Chaînes d'une catégorie (la catégorie virtuelle comprise).
    fun inCat(chans: List<Channel>, cat: String): List<Channel> =
        if (cat == CAT) list(chans) else chans.filter { it.cat == cat }
    fun isIn(c: Channel, cat: String): Boolean = if (cat == CAT) c.id in ids else c.cat == cat
}

// Zapping dans les favoris : une chaîne lancée depuis « ★ Favorites » -> Haut / Bas restent dans les favoris.
object FavZap { var on = false }
