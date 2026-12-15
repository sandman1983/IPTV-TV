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

    // Langue choisie avec la pastille FR / ES / EN à côté du micro (Live TV et VOD), gardée d'une fois sur l'autre.
    private val ORDER = listOf("fr-FR", "es-ES", "en-US")
    private val cur = androidx.compose.runtime.mutableStateOf("")
    fun lang(c: android.content.Context): String {
        if (cur.value.isEmpty()) cur.value = PlayerPrefs.sp(c).getString("voice_lang", "fr-FR").takeIf { it in ORDER } ?: "fr-FR"
        return cur.value
    }
    fun label(c: android.content.Context): String = lang(c).take(2).uppercase()
    fun cycle(c: android.content.Context) {
        val n = ORDER[(ORDER.indexOf(lang(c)) + 1) % ORDER.size]
        cur.value = n
        PlayerPrefs.sp(c).edit().putString("voice_lang", n).apply()
    }

    private fun primary(): String {
        val l = Locale.getDefault().language
        return LANGS.firstOrNull { it.startsWith(l) } ?: "es-ES"
    }

    // lang : langue principale imposée (Live TV : français, comme avant) ; sinon celle de l'appareil.
    fun intent(prompt: String? = null, lang: String? = null): Intent {
        val main = lang ?: primary()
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
