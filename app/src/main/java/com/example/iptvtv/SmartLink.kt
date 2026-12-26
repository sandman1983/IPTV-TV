package com.example.iptvtv

// Beaucoup de liens M3U de fournisseurs contiennent les identifiants (get.php?username=…&password=…) : le même abonnement
// s'ouvre alors en Xtream Codes, avec les films, les séries et le replay, que la liste M3U ne donne pas.
// Seulement pour un lien qu'on ajoute (jamais une source déjà enregistrée : ses chaînes y perdraient leurs réglages).

// Serveur, utilisateur, mot de passe et sortie d'un tel lien ; null = une liste M3U ordinaire.
// Les identifiants restent écrits comme dans le lien (l'app les remet tels quels dans ses adresses).
fun loginInLink(link: String): List<String>? {
    val u = link.trim()
    val m = Regex("^(https?://[^/?#\\s]+(?:/[^?#\\s]*)?)/get\\.php\\?([^#\\s]+)", RegexOption.IGNORE_CASE).find(u) ?: return null
    val q = m.groupValues[2].split('&').associate { it.substringBefore('=').lowercase() to it.substringAfter('=', "") }
    val user = q["username"].orEmpty(); val pass = q["password"].orEmpty()
    if (user.isEmpty() || pass.isEmpty()) return null
    val out = q["output"].orEmpty().lowercase()
    return listOf(m.groupValues[1].trimEnd('/'), user, pass, if (out == "ts" || out == "mpegts") "ts" else "m3u8")
}
