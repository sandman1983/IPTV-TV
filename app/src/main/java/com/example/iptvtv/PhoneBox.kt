package com.example.iptvtv

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.common.BitMatrix
import com.google.zxing.qrcode.QRCodeWriter
import java.net.Inet4Address
import java.net.NetworkInterface

// Adresse de la TV sur le réseau de la maison (câble d'abord, puis Wi-Fi ; jamais un VPN).
private fun homeIp(): String? = try {
    NetworkInterface.getNetworkInterfaces().toList()
        .filter { it.isUp && !it.isLoopback && !it.isPointToPoint && !it.name.startsWith("tun") && !it.name.startsWith("ppp") }
        .sortedBy { if (it.name.startsWith("eth")) 0 else if (it.name.startsWith("wlan")) 1 else 2 }
        .firstNotNullOfOrNull { n -> n.inetAddresses.toList().firstOrNull { it is Inet4Address && it.isSiteLocalAddress }?.hostAddress }
} catch (e: Exception) { null }

// La même vérification que le formulaire de la TV, avec les mêmes messages.
private fun checkPhone(l: PhoneLogin): String {
    // Lien : s'il contient les identifiants, il sera ajouté en Xtream (essayé ici, pendant que le téléphone attend).
    if (l.m3u) { phoneSmart = l to kotlinx.coroutines.runBlocking { smartSource(plainSource(l)) }; return "" }
    if (l.insecure) PlayerPrefs.applyInsecure(true)
    val a = kotlinx.coroutines.runBlocking { fetchAccount(plainSource(l)) }
    return when {
        a.startsWith("Status:") -> ""
        a.startsWith("Login refused") -> "Wrong username or password."
        !l.insecure && Regex("(?i)cert|ssl|trust anchor|hostname").containsMatchIn(a) -> "cert|This server's security certificate can't be verified."
        a.startsWith("No answer") -> "This server didn't recognise the login. Check the three fields."
        else -> "Can't reach this server. Check the address and your connection."
    }
}

@Volatile private var phoneSmart: Pair<PhoneLogin, Source>? = null
fun phoneSource(l: PhoneLogin): Source = phoneSmart?.takeIf { it.first === l }?.second ?: plainSource(l)
private fun plainSource(l: PhoneLogin): Source {
    val id = "s${System.currentTimeMillis()}"
    if (l.m3u) return Source(id, "Playlist M3U", "m3u", url = if (l.url.startsWith("http")) l.url else "http://${l.url}")
    val h = norm(l.host)
    return Source(id, h, "xtream", h, l.user, l.pass, insecure = l.insecure)
}

// QR code et marche à suivre. La page du téléphone n'existe que pendant que ce bloc est affiché.
@Composable
fun PhoneBox(qr: Int = 150, onLogin: (PhoneLogin) -> Unit) {
    val send by rememberUpdatedState(onLogin)
    var addr by remember { mutableStateOf<String?>(null) }      // null = en cours, "" = pas de réseau
    DisposableEffect(Unit) {
        val main = android.os.Handler(android.os.Looper.getMainLooper())
        var live = true
        var srv: PhoneServer? = null
        Thread {
            val s = try { homeIp()?.let { PhoneServer(it, { x -> tr(x) }, ::checkPhone) { l -> main.post { if (live) send(l) } } } } catch (e: Exception) { null }
            s?.start()
            main.post { if (live) { srv = s; addr = s?.address.orEmpty() } else Thread { s?.stop() }.start() }
        }.start()
        onDispose { live = false; val s = srv; Thread { s?.stop() }.start() }
    }
    val a = addr
    val code: BitMatrix? = remember(a) {
        if (a.isNullOrEmpty()) null
        else try { QRCodeWriter().encode(a, BarcodeFormat.QR_CODE, 0, 0, mapOf(EncodeHintType.MARGIN to 0)) } catch (e: Exception) { null }
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(20.dp)) {
        // Toujours noir sur blanc, quel que soit le thème : les téléphones le lisent mieux.
        Canvas(Modifier.size(qr.dp).clip(RoundedCornerShape(10.dp)).background(Color.White)) {
            val m = code ?: return@Canvas
            val px = (size.width / (m.width + 6)).toInt().coerceAtLeast(1).toFloat()
            val o = ((size.width - px * m.width) / 2f).toInt().toFloat()
            for (y in 0 until m.height) for (x in 0 until m.width) if (m.get(x, y)) drawRect(Color.Black, Offset(o + x * px, o + y * px), Size(px, px))
        }
        Column(Modifier.widthIn(max = 330.dp)) {
            if (a != null && a.isEmpty()) Text(tr("This TV isn't connected to a network."), color = Th.text, fontSize = 14.sp)
            else {
                @Composable fun step(n: Int, t: String) = Text("$n.  " + tr(t), color = Th.text, fontSize = 14.sp, lineHeight = 19.sp, modifier = Modifier.padding(bottom = 6.dp))
                step(1, "Connect the phone to the same network as this TV")
                step(2, "Scan the code with the phone's camera")
                step(3, "Type the login on the phone")
                Spacer(Modifier.height(6.dp))
                Text(tr("Or open this address on the phone:"), color = Th.sub, fontSize = 12.sp)
                Text(a?.removePrefix("http://") ?: "\u2026", color = Th.text, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1)
            }
        }
    }
}
