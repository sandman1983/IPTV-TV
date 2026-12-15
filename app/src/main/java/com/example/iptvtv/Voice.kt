package com.example.iptvtv

import android.content.Intent
import android.speech.RecognizerIntent
import java.util.Locale

// Recherche au micro : espagnol, français et anglais reconnus dans la même écoute.
// La langue principale suit celle de l'appareil (si c'est l'une des trois, sinon l'espagnol) ;
// les deux autres sont données en langues "additionnelles" : le service de Google détecte celle qu'on parle.
// On demande plusieurs propositions et on garde celle qui correspond le mieux aux titres disponibles.
object Voice {
    private val LANGS = listOf("es-ES", "fr-FR", "en-US")

    private fun primary(): String {
        val l = Locale.getDefault().language
        return LANGS.firstOrNull { it.startsWith(l) } ?: "es-ES"
    }

    fun intent(prompt: String? = null): Intent {
        val main = primary()
        val others = LANGS.filter { it != main }
        return Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, main)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, main)
            putExtra(RecognizerIntent.EXTRA_ONLY_RETURN_LANGUAGE_PREFERENCE, false)
            // Langues supplémentaires (service de reconnaissance de Google) : détection automatique entre les trois.
            putExtra("android.speech.extra.EXTRA_ADDITIONAL_LANGUAGES", others.toTypedArray())
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            if (prompt != null) putExtra(RecognizerIntent.EXTRA_PROMPT, prompt)
        }
    }

    // Parmi les propositions, celle qui trouve le plus de titres ; à égalité, la première (la plus probable).
    fun pick(list: List<String>?, score: (String) -> Int): String? {
        val l = list?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty()
        if (l.isEmpty()) return null
        if (l.size == 1) return l[0]
        var best = l[0]; var bestS = score(best)
        for (i in 1 until l.size) {
            val s = score(l[i])
            if (s > bestS) { best = l[i]; bestS = s }
        }
        return best
    }
}
