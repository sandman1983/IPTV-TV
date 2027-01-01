package com.example.iptvtv

import android.content.Context
import coil.Coil
import coil.request.CachePolicy
import coil.request.ErrorResult
import coil.request.ImageRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap

// Chaînes où mène le prochain appui sur Haut ou Bas, la plus proche d'abord (la liste tourne en rond, comme le zapping).
internal fun zapNear(n: Int, i: Int): List<Int> =
    if (i !in 0 until n) emptyList() else listOf(1, -1, 2, -2).map { (i + it + 2 * n) % n }.filter { it != i }.distinct()

// Liste (sans tourner en rond) : k lignes après et avant celles déjà visibles (from..to), la plus proche d'abord.
internal fun listNear(n: Int, from: Int, to: Int, k: Int): List<Int> =
    (1..k).flatMap { listOf(to + it, from - it) }.filter { it in 0 until n }

// Préchargement discret des vignettes (comme Netflix / Google TV) : les images qu'on va probablement voir
// sont mises sur le disque avant que la sélection n'arrive.
// Limites : 3 téléchargements à la fois pour toute l'app, images déjà sur le disque ignorées,
// et un serveur qui répond "trop de demandes" / refuse n'est plus sollicité pendant 10 minutes.
// Annulé automatiquement quand la sélection ou la zone visible change (on ne télécharge pas ce qu'on a dépassé).
object PicPrefetch {
    private val gate = Semaphore(3)
    private val pause = ConcurrentHashMap<String, Long>()
    private val seen: MutableSet<String> = Collections.newSetFromMap(ConcurrentHashMap<String, Boolean>())
    private const val PAUSE_MS = 10 * 60_000L

    private fun hostOf(u: String) = try { android.net.Uri.parse(u).host ?: "" } catch (e: Exception) { "" }

    private fun paused(h: String): Boolean {
        val until = pause[h] ?: return false
        if (System.currentTimeMillis() < until) return true
        pause.remove(h)
        return false
    }

    suspend fun run(ctx: Context, urls: List<String>) {
        val app = ctx.applicationContext
        val loader = Coil.imageLoader(app)
        coroutineScope {
            for (u in urls.distinct()) {
                if (u.isBlank() || !u.startsWith("http") || u in seen) continue
                val h = hostOf(u)
                if (paused(h)) continue
                // Déjà sur le disque : rien à télécharger.
                val onDisk = try { loader.diskCache?.openSnapshot(u)?.use { true } ?: false } catch (e: Exception) { false }
                if (onDisk) { seen.add(u); continue }
                launch {
                    gate.withPermit {
                        if (paused(h)) return@withPermit
                        try {
                            // Petite taille au décodage (rapide) ; le fichier d'origine, lui, est gardé sur le disque
                            // et resservi tout de suite à la vraie vignette.
                            val r = loader.execute(
                                ImageRequest.Builder(app).data(u).size(96, 54)
                                    .memoryCachePolicy(CachePolicy.DISABLED)
                                    .build()
                            )
                            if (r is ErrorResult) {
                                val code = (r.throwable as? coil.network.HttpException)?.response?.code
                                if (code == 429 || code == 403 || code == 503) pause[h] = System.currentTimeMillis() + PAUSE_MS
                            } else {
                                seen.add(u)
                            }
                        } catch (e: Exception) {
                            if (e is CancellationException) throw e
                        }
                    }
                }
            }
        }
    }
}
