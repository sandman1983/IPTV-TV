package com.example.iptvtv

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.google.android.gms.tasks.Task
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.common.model.RemoteModelManager
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.TranslateRemoteModel
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.Translator
import com.google.mlkit.nl.translate.TranslatorOptions
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine

// Langue d'un texte d'après ses petits mots (« und », « het », « the »…) : on se fie au texte, pas à la chaîne.
// null : trop court ou pas clair ; on ne traduit alors rien.
internal object TextLang {
    private val W = mapOf(
        "de" to "der die das und ist nicht ein eine einen einem einer eines mit von vom für auf den dem des im zu zum zur sich auch wird werden als bei nach sein seine seinen ihr ihre ihren er sie es doch aber aus über wurde sind hat haben noch nur wenn dass",
        "nl" to "de het een van en niet is op voor met zijn dat die te wordt worden aan naar om haar hun ook uit bij maar hij ze er heeft hebben nog als deze tot door over wat",
        "en" to "the and of to is in his her with for on a an as at by from that are was were be has have not but they their he she it who when after this",
        "pt" to "o a os as um uma não do da dos das em no na para com que se por mais ao seu sua é e de mas quando",
        "es" to "el la los las un una no del de en para con que se por más al su sus es y pero cuando lo como",
        "fr" to "le la les un une des du et est dans sur pour avec qui que ne pas au aux se ses son sa il elle mais de en par plus"
    ).mapValues { it.value.split(' ').toHashSet() }
    private val SPLIT = Regex("[^\\p{L}]+")

    fun of(text: String): String? {
        val words = text.take(600).lowercase().split(SPLIT).filter { it.isNotEmpty() }
        if (words.size < 4) return null
        val n = W.mapValues { (_, set) -> words.count { it in set } }.entries.sortedByDescending { it.value }
        return if (n[0].value >= 2 && n[0].value > n[1].value) n[0].key else null
    }
}

// Descriptions traduites en anglais, sur l'appareil (ML Kit, le moteur hors ligne de Google Traduction). Essai : allemand seulement,
// liste verticale seulement. Seul l'affichage change : le texte d'origine du guide sert toujours aux recherches.
object Translate {
    var on by mutableStateOf(false); private set
    // "" : rien ; "load" : langue en téléchargement ; "ready" ; "fail"
    var state by mutableStateOf(""); private set
    private var tr: Translator? = null
    private val done = object : LinkedHashMap<String, String>(64, 0.75f, true) {
        override fun removeEldestEntry(e: MutableMap.MutableEntry<String, String>?) = size > 400
    }
    private fun prefs(c: Context) = c.getSharedPreferences("translate", 0)

    fun load(c: Context) { if (!on && prefs(c).getBoolean("de", false)) { on = true; start() } }

    fun set(c: Context, v: Boolean) {
        if (v == on) return
        on = v
        prefs(c).edit().putBoolean("de", v).apply()
        if (v) start() else {
            state = ""
            try { tr?.close() } catch (e: Exception) { }
            tr = null
            // Éteint : la langue est effacée de l'appareil.
            try { RemoteModelManager.getInstance().deleteDownloadedModel(TranslateRemoteModel.Builder(TranslateLanguage.GERMAN).build()) } catch (e: Exception) { }
        }
    }

    private fun start() {
        state = "load"
        try {
            val t = Translation.getClient(TranslatorOptions.Builder().setSourceLanguage(TranslateLanguage.GERMAN).setTargetLanguage(TranslateLanguage.ENGLISH).build())
            tr = t
            t.downloadModelIfNeeded(DownloadConditions.Builder().build())
                .addOnSuccessListener { if (tr === t) state = "ready" }
                .addOnFailureListener { if (tr === t) state = "fail" }
        } catch (e: Throwable) { tr = null; state = "fail" }
    }

    private suspend fun <T> Task<T>.orNull(): T? = suspendCancellableCoroutine { k ->
        addOnCompleteListener { if (k.isActive) k.resume(if (it.isSuccessful) it.result else null) }
    }

    fun cached(text: String): String? = synchronized(done) { done[text] }

    // Traduction, ou null (autre langue, pas prêt, échec) : on garde alors l'original.
    suspend fun en(text: String): String? {
        cached(text)?.let { return it }
        val t = tr ?: return null
        if (state != "ready" || TextLang.of(text) != "de") return null
        return try {
            // Ligne par ligne : les paragraphes restent en place.
            val out = ArrayList<String>()
            for (l in text.split('\n')) out.add(if (l.isBlank()) l else t.translate(l).orNull() ?: return null)
            out.joinToString("\n").also { synchronized(done) { done[text] = it } }
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { null }
    }

    suspend fun warm(texts: List<String>) { if (on && state == "ready") for (t in texts) if (t.isNotBlank()) en(t) }
}

// Texte à montrer : la traduction si elle existe, sinon l'original (remplacé dès qu'elle arrive).
@Composable
fun translated(text: String): String {
    if (!Translate.on || Translate.state != "ready") return text
    var out by remember(text) { mutableStateOf(Translate.cached(text)) }
    LaunchedEffect(text) { if (out == null) out = Translate.en(text) }
    return out ?: text
}
