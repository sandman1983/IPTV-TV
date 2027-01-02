package com.example.iptvtv

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// Première ouverture (aucune source) : une page d'accueil simple à la place des Réglages.
// 1) quatre tuiles (téléphone, identifiants, lien, restauration) ; 2) un formulaire court ; 3) le chargement, puis l'accueil.
// Le reste (guides, sortie HLS/TS, User-Agent…) se règle plus tard dans Settings › Sources.
object Welcome {
    var page by mutableStateOf("")        // "" = les tuiles, "phone" = QR code, "xtream" ou "m3u" = formulaire
    var tile = 3                          // tuile quittée : Retour y revient
    var host by mutableStateOf("")
    var user by mutableStateOf("")
    var pass by mutableStateOf("")
    var url by mutableStateOf("")
    var err by mutableStateOf("")
    fun clear() { page = ""; tile = 3; host = ""; user = ""; pass = ""; url = ""; err = "" }
}

private val W_BG = Color(0xFF06070B)   // même fond que l'écran de démarrage

@Composable
fun WelcomeBg(content: @Composable BoxScope.() -> Unit) {
    AlwaysDark()
    val gold = Th.sel
    Box(
        Modifier.fillMaxSize().background(W_BG).drawBehind {
            // Anneaux fins en bas à droite, comme dans Football et Enregistrements.
            val c = Offset(size.width * 0.96f, size.height * 1.02f)
            for (i in 1..3) drawCircle(gold.copy(alpha = 0.10f - i * 0.02f), radius = size.height * (0.30f + i * 0.17f), center = c, style = Stroke(1.5.dp.toPx()))
        },
        content = content
    )
}

@Composable
fun WelcomeScreen(onSource: (Source) -> Unit, onRestore: (List<Source>, Cfg, org.json.JSONObject?) -> Unit) {
    val ctx = LocalContext.current
    var restoring by remember { mutableStateOf(false) }
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            try {
                val t = ctx.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } ?: ""
                val r = importConfig(t)
                if (r == null) Welcome.err = "This is not an Elite TV backup file."
                else if (r.first.isEmpty()) Welcome.err = "This backup has no playlist in it."
                else {
                    Welcome.err = ""; restoring = true
                    onRestore(r.first, r.second, try { org.json.JSONObject(t).optJSONObject("prefs") } catch (e: Exception) { null })
                }
            } catch (e: Exception) { Welcome.err = "This file can't be read." }
        }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            try { ctx.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (e: Exception) { }
            Welcome.url = uri.toString()
            onSource(Source("s${System.currentTimeMillis()}", "Playlist M3U", "m3u", url = uri.toString()))
        }
    }
    WelcomeBg {
        if (restoring) {
            Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                EliteLogo(Modifier.size(64.dp))
                Spacer(Modifier.height(18.dp))
                Text(tr("Restoring\u2026"), color = Th.text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(4.dp))
                Text(tr("Elite TV restarts by itself. If it closes, just open it again."), color = Th.sub, fontSize = 13.sp)
            }
        }
        else if (Welcome.page.isEmpty()) Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
            EliteLogo(Modifier.size(60.dp))
            Spacer(Modifier.height(16.dp))
            Text(tr("Welcome to Elite TV"), color = Th.text, fontSize = 24.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(4.dp))
            Text(tr("Add your TV subscription to start"), color = Th.sub, fontSize = 14.sp)
            Spacer(Modifier.height(26.dp))
            val reqs = remember { List(4) { FocusRequester() } }
            LaunchedEffect(Unit) {
                for (k in 0 until 20) { try { reqs[Welcome.tile].requestFocus(); break } catch (e: Exception) { }; delay(40) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                // Le plus simple d'abord : taper sur un téléphone plutôt qu'à la télécommande.
                WTile(3, "With a phone", "Scan a QR code", reqs[3]) { Welcome.err = ""; Welcome.page = "phone" }
                WTile(0, "Username and password", "Xtream Codes", reqs[0]) { Welcome.err = ""; Welcome.page = "xtream" }
                WTile(1, "Playlist link", "M3U link or file", reqs[1]) { Welcome.err = ""; Welcome.page = "m3u" }
                WTile(2, "Restore from another device", "Saved backup file", reqs[2]) {
                    try { importer.launch(arrayOf("*/*")) } catch (e: Exception) { Welcome.err = "No file browser on this TV." }
                }
            }
            // Place toujours gardée : rien ne bouge quand un message apparaît.
            Box(Modifier.height(40.dp), contentAlignment = Alignment.Center) { WErr(Welcome.err) }
        }
        else if (Welcome.page == "phone") Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
            BackHandler { Welcome.err = ""; Welcome.page = "" }
            Text(tr("With a phone"), color = Th.text, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(18.dp))
            PhoneBox(170) { l ->
                // Gardé dans le formulaire : si le chargement échoue ensuite, tout est déjà tapé.
                if (l.m3u) Welcome.url = l.url else { Welcome.host = l.host; Welcome.user = l.user; Welcome.pass = l.pass }
                Welcome.page = if (l.m3u) "m3u" else "xtream"
                onSource(phoneSource(l))
            }
            Spacer(Modifier.height(20.dp))
            val fr = remember { FocusRequester() }
            LaunchedEffect(Unit) { for (k in 0 until 20) { try { fr.requestFocus(); break } catch (e: Exception) { }; delay(40) } }
            Box(Modifier.width(260.dp)) { WButton("Type with the remote", false, fr) { Welcome.page = "xtream" } }
        }
        else Box(Modifier.align(Alignment.TopCenter).padding(top = 44.dp)) {
            WelcomeForm(Welcome.page == "m3u", {
                try { picker.launch(arrayOf("*/*")) } catch (e: Exception) { Welcome.err = "No file browser on this TV. Use a link instead." }
            }, onSource)
        }
    }
}

@Composable
private fun WErr(t: String) { if (t.isNotEmpty()) Text("\u26A0  " + tr(t), color = Color(0xFFFFB4A9), fontSize = 13.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center) }

@Composable
private fun WTile(kind: Int, title: String, sub: String, req: FocusRequester, onClick: () -> Unit) {
    var f by remember { mutableStateOf(false) }
    val sh = RoundedCornerShape(14.dp)
    val solid = f && Th.solidFocus
    val ink = if (solid) Th.focusText else Th.text
    Column(
        Modifier.size(196.dp, 116.dp).focusRequester(req)
            .onFocusChanged { f = it.isFocused; if (it.isFocused) Welcome.tile = kind }
            .clip(sh)
            .background(if (solid) Th.focusBg else Color.White.copy(alpha = if (f) 0.14f else 0.06f))
            .then(if (f) Modifier.glassFrame(sh, width = 2.dp) else Modifier.softEdge(sh, Color.White.copy(alpha = 0.12f)))
            .clickable(remember { MutableInteractionSource() }, null) { onClick() }
            .padding(14.dp)
    ) {
        WIcon(kind, if (solid) Th.focusText else if (f) Th.sel else Th.text.copy(alpha = 0.8f))
        Spacer(Modifier.weight(1f))
        Text(tr(title), color = ink, fontSize = 14.sp, lineHeight = 17.sp, fontWeight = FontWeight.Bold, maxLines = 2)
        Spacer(Modifier.height(2.dp))
        Text(tr(sub), color = if (solid) Th.focusSub else Th.sub, fontSize = 12.sp, maxLines = 1)
    }
}

// Icônes au trait : 0 personne, 1 maillons d'un lien, 2 flèche vers un appareil, 3 téléphone.
@Composable
private fun WIcon(kind: Int, col: Color) {
    Canvas(Modifier.size(22.dp)) {
        val w = size.width
        val st = Stroke(w * 0.09f, cap = StrokeCap.Round)
        fun ln(x0: Float, y0: Float, x1: Float, y1: Float) = drawLine(col, Offset(w * x0, w * y0), Offset(w * x1, w * y1), w * 0.09f, StrokeCap.Round)
        when (kind) {
            0 -> {
                drawCircle(col, w * 0.19f, Offset(w * 0.5f, w * 0.28f), style = st)
                drawArc(col, 180f, 180f, false, Offset(w * 0.14f, w * 0.58f), Size(w * 0.72f, w * 0.68f), style = st)
            }
            1 -> {
                drawArc(col, 90f, 180f, false, Offset(w * 0.05f, w * 0.30f), Size(w * 0.40f, w * 0.40f), style = st)
                drawArc(col, 270f, 180f, false, Offset(w * 0.55f, w * 0.30f), Size(w * 0.40f, w * 0.40f), style = st)
                ln(0.25f, 0.30f, 0.38f, 0.30f); ln(0.25f, 0.70f, 0.38f, 0.70f)
                ln(0.62f, 0.30f, 0.75f, 0.30f); ln(0.62f, 0.70f, 0.75f, 0.70f)
                ln(0.34f, 0.50f, 0.66f, 0.50f)
            }
            3 -> {
                drawRoundRect(col, Offset(w * 0.25f, w * 0.06f), Size(w * 0.5f, w * 0.88f), cornerR(w * 0.1f), style = st)
                ln(0.44f, 0.80f, 0.56f, 0.80f)
            }
            else -> {
                ln(0.5f, 0.10f, 0.5f, 0.58f); ln(0.32f, 0.42f, 0.5f, 0.60f); ln(0.68f, 0.42f, 0.5f, 0.60f)
                ln(0.12f, 0.66f, 0.12f, 0.88f); ln(0.12f, 0.88f, 0.88f, 0.88f); ln(0.88f, 0.88f, 0.88f, 0.66f)
            }
        }
    }
}

@Composable
private fun WButton(label: String, main: Boolean, req: FocusRequester? = null, onClick: () -> Unit) {
    var f by remember { mutableStateOf(false) }
    val sh = RoundedCornerShape(10.dp)
    val solid = f && Th.solidFocus
    Box(
        Modifier.fillMaxWidth().height(38.dp).then(if (req != null) Modifier.focusRequester(req) else Modifier).onFocusChanged { f = it.isFocused }.clip(sh)
            .background(if (solid) Th.focusBg else Color.White.copy(alpha = if (f) 0.16f else if (main) 0.10f else 0.04f))
            .then(if (f) Modifier.glassFrame(sh, width = 2.dp) else Modifier.softEdge(sh, Color.White.copy(alpha = 0.12f)))
            .clickable(remember { MutableInteractionSource() }, null) { onClick() },
        contentAlignment = Alignment.Center
    ) { Text(tr(label), color = if (solid) Th.focusText else Th.text, fontSize = 14.sp, fontWeight = if (main) FontWeight.Bold else FontWeight.Medium, maxLines = 1) }
}

@Composable
private fun WelcomeForm(m3u: Boolean, onFile: () -> Unit, onSource: (Source) -> Unit) {
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var cert by remember { mutableStateOf(false) }   // certificat refusé : on propose de se connecter quand même
    BackHandler { Welcome.err = ""; Welcome.page = "" }
    fun connect(insecure: Boolean) {
        if (busy) return
        Welcome.err = ""
        if (m3u) {
            val t = Welcome.url.trim()
            if (t.isEmpty()) { Welcome.err = "Enter the link first."; return }
            val s = Source("s${System.currentTimeMillis()}", "Playlist M3U", "m3u", url = if (t.startsWith("http") || t.startsWith("content://") || t.startsWith("file://")) t else "http://$t")
            // Lien avec les identifiants : ajouté en Xtream si le fournisseur l'accepte.
            if (loginInLink(s.url) == null) onSource(s)
            else { busy = true; scope.launch { val r = smartSource(s); busy = false; onSource(r) } }
            return
        }
        if (Welcome.host.isBlank()) { Welcome.err = "Enter the server address."; return }
        if (Welcome.user.isBlank() || Welcome.pass.isBlank()) { Welcome.err = "Enter the username and the password."; return }
        val h = norm(Welcome.host)
        val s = Source("s${System.currentTimeMillis()}", h, "xtream", h, Welcome.user.trim(), Welcome.pass.trim(), insecure = insecure)
        busy = true
        scope.launch {
            // Vérifié avant d'enregistrer : en cas d'erreur, tout ce qui a été tapé reste en place.
            if (insecure) PlayerPrefs.applyInsecure(true)
            val a = fetchAccount(s)
            busy = false
            if (a.startsWith("Status:")) { onSource(s); return@launch }
            cert = !insecure && Regex("(?i)cert|ssl|trust anchor|hostname").containsMatchIn(a)
            Welcome.err = when {
                a.startsWith("Login refused") -> "Wrong username or password."
                cert -> "This server's security certificate can't be verified."
                a.startsWith("No answer") -> "This server didn't recognise the login. Check the three fields."
                else -> "Can't reach this server. Check the address and your connection."
            }
        }
    }
    Column(Modifier.width(380.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(tr(if (m3u) "Playlist link" else "Username and password"), color = Th.text, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(2.dp))
        Text(tr("Your provider sent you " + (if (m3u) "this link" else "these")), color = Th.sub, fontSize = 13.sp)
        Spacer(Modifier.height(14.dp))
        if (m3u) PInput("Playlist address (URL)", Welcome.url, { Welcome.url = it }, autoFocus = true)
        else {
            PInput("Server (http://host:port)", Welcome.host, { Welcome.host = it }, autoFocus = true)
            PInput("Username", Welcome.user, { Welcome.user = it })
            PInput("Password", Welcome.pass, { Welcome.pass = it })
        }
        Spacer(Modifier.height(12.dp))
        WButton(if (busy) "Checking\u2026" else "Connect", true) { connect(false) }
        if (cert) { Spacer(Modifier.height(8.dp)); WButton("Connect anyway (less secure)", false) { connect(true) } }
        if (m3u) { Spacer(Modifier.height(8.dp)); WButton("Choose a file on this device", false) { onFile() } }
        Spacer(Modifier.height(12.dp))
        WErr(Welcome.err)
    }
}

// Chargement de la première source : chaînes trouvées, puis guide. L'accueil s'ouvre quand tout est prêt,
// ou après 30 s si les chaînes sont là (le guide continue derrière). Aucune chaîne : retour au formulaire.
@Composable
fun FirstLoad(status: String, count: Int, guide: Boolean, onDone: () -> Unit, onFail: (String) -> Unit) {
    val st by rememberUpdatedState(status)
    val n by rememberUpdatedState(count)
    val end by rememberUpdatedState(onDone)
    BackHandler { if (guide) end() else onFail("") }      // catégories déjà choisies : Retour ouvre l'app sans attendre le guide
    LaunchedEffect(guide) {
        val t0 = System.currentTimeMillis()
        // Attend que le chargement ait vraiment commencé.
        while (!guide && !st.startsWith("Loading") && System.currentTimeMillis() - t0 < 5000L) delay(50)
        while (true) {
            val busy = st.startsWith("Loading")
            // Première étape : dès que les chaînes sont là. Deuxième : le guide, 30 s au plus.
            if (n > 0 && !guide) { delay(700); end(); return@LaunchedEffect }
            if (guide && (!busy || System.currentTimeMillis() - t0 > 30_000L)) { end(); return@LaunchedEffect }
            if (!guide && n == 0 && !busy) { onFail("No channels found. Check the address and try again."); return@LaunchedEffect }
            delay(150)
        }
    }
    val g = Regex("guide (\\d+)/(\\d+)").find(status)
    val frac by androidx.compose.animation.core.animateFloatAsState(
        if (count == 0) 0.12f else if (g == null) 1f else 0.35f + 0.6f * (g.groupValues[1].toFloat() - 0.5f) / g.groupValues[2].toFloat().coerceAtLeast(1f), label = "fl"
    )
    WelcomeBg {
        // Rien à choisir ici : le focus reste sur la page (Retour fonctionne).
        Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
            EliteLogo(Modifier.size(64.dp))
            Spacer(Modifier.height(18.dp))
            Text(tr("Getting everything ready"), color = Th.text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(14.dp))
            Text(if (count > 0) "\u2713  " + tr("$count channels found") else tr("Loading channels\u2026"), color = if (count > 0) Th.text else Th.sub, fontSize = 14.sp)
            Spacer(Modifier.height(4.dp))
            Text(if (g != null) tr("Loading guide ${g.groupValues[1]} of ${g.groupValues[2]}\u2026") else "", color = Th.sub, fontSize = 14.sp)
            Spacer(Modifier.height(18.dp))
            Box(Modifier.width(240.dp).height(3.dp).background(Color.White.copy(alpha = 0.18f))) {
                Box(Modifier.fillMaxWidth(frac.coerceIn(0f, 1f)).height(3.dp).background(Th.sel))
            }
        }
    }
}
