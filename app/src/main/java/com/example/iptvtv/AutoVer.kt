package com.example.iptvtv

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// « Switch version automatically » (Réglages > Player, éteint au départ) : une chaîne en direct qui ne marche plus
// passe à la suivante de ses « Other version ». Rien n'est retenu : la chaîne rouvre toujours sur son flux habituel.

// Depuis combien de temps la chaîne est-elle morte, et faut-il changer ? (sans Android : testé dans AutoVerTest)
internal class DeadWatch {
    var dead = 0L
        private set
    private var fine = 0L
    private var net = false          // internet répond, vérifié pendant cette panne
    // Le contrôle d'internet commence avant la fin de l'attente : une coupure courte de la box est vue aussi.
    val ask: Boolean get() = dead >= ASK
    fun reset() { dead = 0L; fine = 0L; net = false }

    // ok : réponse du dernier contrôle. Pas d'internet : ce n'est pas la chaîne. On lui laisse ensuite le temps de revenir.
    fun answer(ok: Boolean) { if (ok) { if (dead > 0L) net = true } else { dead = -GRACE; net = false } }

    // alive : l'image avance. refused : le serveur répond « introuvable / refusé » (internet marche donc). limit : attente avant de changer.
    fun tick(ms: Long, alive: Boolean, refused: Boolean, limit: Long): Boolean {
        if (alive) { dead = 0L; net = false; fine += ms; return false }
        fine = 0L
        dead += ms
        return if (refused) dead >= REFUSED else dead >= limit && net
    }
    // Lecture normale depuis une minute : une nouvelle panne pourra réessayer toutes les versions.
    val healthy: Boolean get() = fine >= 60_000L

    companion object {
        const val FIRST = 12_000L
        const val NEXT = 10_000L
        private const val ASK = 4_000L
        private const val GRACE = 6_000L
        private const val REFUSED = 4_000L
    }
}

object AutoVer {
    // Chaîne et adresse de la version prise toute seule (0 = aucune).
    var chId = 0
        private set
    private var url = ""
    var say by mutableStateOf("")     // message à montrer quand la chaîne est à l'écran
    internal val tried = HashSet<String>()
    internal val watch = DeadWatch()
    internal var over = false           // toutes essayées : on reste sur le flux habituel

    // La chaîne est (re)lancée normalement.
    fun reset() { chId = 0; url = ""; tried.clear(); over = false; say = ""; watch.reset() }
    internal fun took(id: Int, u: String) { chId = id; url = u; watch.reset() }
    internal fun back() { chId = 0; url = ""; over = true; watch.reset() }
    // Adresse jouée en ce moment à la place du flux habituel, sinon null.
    fun urlOf(id: Int): String? = url.takeIf { id == chId && it.isNotEmpty() }

    // Versions à essayer, dans l'ordre de « Other version » ; le flux d'origine d'abord si une autre a été choisie à la main.
    internal fun next(own: String, first: String, vers: List<Pair<String, String>>, tried: Set<String>): Pair<String, String>? =
        (listOf("" to own, "" to first) + vers).firstOrNull { it.second.isNotBlank() && it.second !in tried }

    internal suspend fun online(): Boolean = withContext(Dispatchers.IO) {
        listOf("https://connectivitycheck.gstatic.com/generate_204", "https://www.cloudflare.com/cdn-cgi/trace").any { a ->
            try {
                val c = URL(a).openConnection() as HttpURLConnection
                c.connectTimeout = 2500; c.readTimeout = 2500; c.useCaches = false
                try { c.responseCode in 200..299 } finally { c.disconnect() }
            } catch (e: Exception) { false }
        }
    }
}
