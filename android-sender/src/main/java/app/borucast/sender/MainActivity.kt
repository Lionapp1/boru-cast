package app.borucast.sender

import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.net.Inet4Address
import java.net.NetworkInterface
import java.util.concurrent.Executors

private val Ink = Color(0xFF090D18)
private val Panel = Color(0xFF151D2D)
private val Cyan = Color(0xFF59D9E8)
private val Muted = Color(0xFF9AA8BD)
private val ioExecutor = Executors.newSingleThreadExecutor()

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = android.graphics.Color.rgb(9, 13, 24)
        window.navigationBarColor = android.graphics.Color.rgb(9, 13, 24)
        setContent { BoruTheme { BoruHome() } }
    }
}

@Composable
private fun BoruTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(primary = Cyan, background = Ink, surface = Panel, onBackground = Color.White, onSurface = Color.White),
        content = content
    )
}

@Composable
private fun BoruHome() {
    val context = LocalContext.current
    val activity = context as ComponentActivity
    var selectedTab by remember { mutableStateOf("Cihazlar") }
    var pickedName by remember { mutableStateOf<String?>(null) }
    var pickedUri by remember { mutableStateOf<Uri?>(null) }
    var receiverUrl by remember { mutableStateOf("") }
    var pin by remember { mutableStateOf("") }
    var token by remember { mutableStateOf<String?>(null) }
    var status by remember { mutableStateOf("Bir içerik seçip alıcıya bağlan.") }
    var statusError by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var fallbackServer by remember { mutableStateOf<LocalCastServer?>(null) }
    var fallbackUrl by remember { mutableStateOf<String?>(null) }
    var receivers by remember { mutableStateOf(listOf<DiscoveredReceiver>()) }
    val discovery = remember { ReceiverDiscovery(context) { list -> activity.runOnUiThread { receivers = list } } }
    DisposableEffect(Unit) { discovery.start(); onDispose { discovery.stop() } }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        uri?.let {
            pickedUri = it
            pickedName = it.lastPathSegment ?: "Seçilen dosya"
            status = "İçerik seçildi. Alıcı PIN'i ile eşleştirip gönder."
            statusError = false
        }
    }

    fun runBg(okMsg: String? = null, work: () -> String) {
        busy = true
        statusError = false
        status = "İşlem yapılıyor..."
        ioExecutor.execute {
            val result = runCatching(work)
            (context as? ComponentActivity)?.runOnUiThread {
                busy = false
                result.onSuccess { msg -> status = okMsg ?: msg; statusError = false }
                    .onFailure { e -> status = e.message ?: "Bilinmeyen hata"; statusError = true }
            }
        }
    }

    Scaffold(
        containerColor = Ink,
        bottomBar = {
            NavigationBar(containerColor = Panel) {
                listOf("Cihazlar", "Medya", "Ayarlar").forEach { item ->
                    NavigationBarItem(
                        selected = selectedTab == item, onClick = { selectedTab = item },
                        icon = { Icon(when (item) { "Medya" -> Icons.Rounded.PermMedia; "Ayarlar" -> Icons.Rounded.Settings; else -> Icons.Rounded.Tv }, item) },
                        label = { Text(item) },
                        colors = NavigationBarItemDefaults.colors(selectedIconColor = Cyan, selectedTextColor = Cyan, indicatorColor = Color(0xFF233447), unselectedIconColor = Muted, unselectedTextColor = Muted)
                    )
                }
            }
        }
    ) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(46.dp).background(Brush.linearGradient(listOf(Cyan, Color(0xFF3477B9))), RoundedCornerShape(15.dp)), contentAlignment = Alignment.Center) {
                        Icon(Icons.Rounded.Cast, null, tint = Ink)
                    }
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text("BÖRÜ CAST", fontSize = 22.sp, fontWeight = FontWeight.Black, letterSpacing = 1.5.sp)
                        Text("Ekranını özgür bırak.", color = Muted, fontSize = 12.sp)
                    }
                }
            }

            item {
                Column(Modifier.fillMaxWidth().background(Brush.linearGradient(listOf(Color(0xFF18384A), Panel)), RoundedCornerShape(22.dp)).padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("ALICIYA BAĞLAN", fontWeight = FontWeight.ExtraBold, fontSize = 22.sp)
                    Text("Aynı Wi-Fi'daki BÖRÜ CAST alıcısını seç veya adresini gir.", color = Muted, fontSize = 13.sp)
                    if (receivers.isEmpty()) {
                        Text("Bulunan alıcı yok. TV'de alıcı uygulamasını aç.", color = Muted, fontSize = 12.sp)
                    } else {
                        receivers.forEach { r ->
                            OutlinedButton(onClick = { receiverUrl = r.url }, modifier = Modifier.fillMaxWidth()) {
                                Text("${r.name} • ${r.url}")
                            }
                        }
                    }
                    OutlinedTextField(receiverUrl, { receiverUrl = it }, label = { Text("Alıcı adresi (ör. http://192.168.1.20:8081)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(pin, { pin = it.filter(Char::isDigit).take(6) }, label = { Text("6 haneli PIN") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Button(
                        onClick = {
                            val base = receiverUrl.trim().ifBlank { status = "Alıcı adresi gir."; statusError = true; return@Button }
                            val p = pin.trim()
                            if (p.length != 6) { status = "PIN 6 haneli olmalı."; statusError = true; return@Button }
                            runBg { CastClient.pair(base, p).token.also { token = it }; "Eşleşme başarılı. Artık içerik gönderebilirsin." }
                        },
                        enabled = !busy, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = Cyan, contentColor = Ink)
                    ) { Text(if (token == null) "EŞLEŞTİR" else "YENİDEN EŞLEŞTİR", fontWeight = FontWeight.Bold) }
                    if (token != null) Text("Eşleşme aktif", color = Cyan, fontSize = 12.sp)
                }
            }

            item { SectionTitle("HIZLI ERİŞİM") }
            item { FeatureCard(Icons.Rounded.PhotoLibrary, "Fotoğraf ve video", "Büyük ekranda görüntüle") { picker.launch(arrayOf("image/*", "video/*")) } }
            item { FeatureCard(Icons.Rounded.MusicNote, "Müzik", "Ses dosyalarını seç") { picker.launch(arrayOf("audio/*")) } }
            item { FeatureCard(Icons.Rounded.FolderOpen, "Dosya gönder", "Telefonundan dosya seç") { picker.launch(arrayOf("*/*")) } }

            item {
                Column(Modifier.fillMaxWidth().background(Panel, RoundedCornerShape(18.dp)).padding(16.dp)) {
                    Text("Seçilen içerik", color = Muted, fontSize = 12.sp)
                    Spacer(Modifier.height(5.dp))
                    Text(pickedName ?: "Henüz dosya seçilmedi", fontWeight = FontWeight.SemiBold)
                }
            }

            item {
                Button(
                    onClick = {
                        val uri = pickedUri ?: run { status = "Önce bir dosya seç."; statusError = true; return@Button }
                        val base = receiverUrl.trim()
                        val t = token
                        if (base.isBlank() || t == null) { status = "Önce alıcı adresi ve PIN ile eşleştir."; statusError = true; return@Button }
                        runBg { val r = CastClient.upload(base, t, context.contentResolver, uri); "Gönderildi: ${r.name}" }
                    },
                    enabled = !busy && pickedUri != null,
                    modifier = Modifier.fillMaxWidth().height(52.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Cyan, contentColor = Ink)
                ) { Icon(Icons.Rounded.Send, null); Spacer(Modifier.width(8.dp)); Text("ALICIYA GÖNDER", fontWeight = FontWeight.Bold) }
            }

            item {
                Column(Modifier.fillMaxWidth().background(Panel, RoundedCornerShape(18.dp)).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Uzaktan komut (deneysel)", fontWeight = FontWeight.SemiBold)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("play" to "Oynat", "pause" to "Duraklat", "stop" to "Durdur").forEach { (cmd, label) ->
                            OutlinedButton(onClick = {
                                val base = receiverUrl.trim(); val t = token ?: return@OutlinedButton
                                runBg { if (CastClient.command(base, t, cmd)) "Komut gönderildi: $label" else "Komut desteklenmiyor veya başarısız" }
                            }, enabled = !busy && token != null) { Text(label) }
                        }
                    }
                    Text("Komut desteği alıcının yeteneğine bağlıdır; sahte başarı gösterilmez.", color = Muted, fontSize = 12.sp)
                }
            }

            item { SectionTitle("TARAYICI ALTERNATİFİ") }
            item {
                Column(Modifier.fillMaxWidth().background(Panel, RoundedCornerShape(18.dp)).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("TV'de uygulama yoksa, telefon bu içerik için yerel web sunucusu açar; TV tarayıcısından adresi gir.", color = Muted, fontSize = 13.sp)
                    Button(onClick = {
                        val uri = pickedUri ?: run { status = "Önce içerik seç."; statusError = true; return@Button }
                        try {
                            fallbackServer?.stop()
                            val server = LocalCastServer(context.contentResolver, uri)
                            server.start()
                            fallbackServer = server
                            fallbackUrl = findLocalIpv4()?.let { "http://$it:8080/" } ?: "IP bulunamadı"
                            status = "Tarayıcı aktarımı hazır. TV tarayıcısında adresi aç ve PIN gir."
                            statusError = false
                        } catch (e: Exception) { status = e.message ?: "Sunucu başlatılamadı"; statusError = true }
                    }, enabled = !busy && pickedUri != null) { Text("Tarayıcı aktarımını başlat") }
                    fallbackUrl?.let {
                        Text("Adres: $it", color = Cyan, fontWeight = FontWeight.SemiBold)
                        Text("PIN: ${fallbackServer?.pairingPin ?: ""}", color = Cyan)
                        TextButton(onClick = { fallbackServer?.stop(); fallbackServer = null; fallbackUrl = null; status = "Tarayıcı aktarımı durduruldu." }) { Text("Durdur", color = Cyan) }
                    }
                }
            }

            item {
                Text(status, color = if (statusError) Color(0xFFFF8A80) else Muted, fontSize = 13.sp)
            }
            item { Text("Yerel Wi-Fi aktarımı • İnternet üzerinden gönderim yapılmaz", color = Muted, fontSize = 11.sp) }
        }
    }

    DisposableEffect(Unit) { onDispose { fallbackServer?.stop() } }
}

@Composable private fun SectionTitle(t: String) { Text(t, color = Muted, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp) }

@Composable
private fun FeatureCard(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, subtitle: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().background(Panel, RoundedCornerShape(18.dp)).clickable(onClick = onClick).padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(48.dp).background(Color(0xFF203448), RoundedCornerShape(14.dp)), contentAlignment = Alignment.Center) { Icon(icon, null, tint = Cyan) }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) { Text(title, fontWeight = FontWeight.Bold); Text(subtitle, color = Muted, fontSize = 12.sp) }
        Icon(Icons.Rounded.ChevronRight, null, tint = Muted)
    }
}

private fun findLocalIpv4(): String? = try {
    NetworkInterface.getNetworkInterfaces().toList().flatMap { it.inetAddresses.toList() }
        .firstOrNull { !it.isLoopbackAddress && it is Inet4Address }?.hostAddress
} catch (_: Exception) { null }
