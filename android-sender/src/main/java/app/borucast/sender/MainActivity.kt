package app.borucast.sender

import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.compose.ui.platform.LocalLifecycleOwner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.Inet4Address
import java.net.NetworkInterface

private val Ink = Color(0xFF090D18)
private val Panel = Color(0xFF151D2D)
private val Panel2 = Color(0xFF1B2638)
private val Cyan = Color(0xFF59D9E8)
private val Muted = Color(0xFF9AA8BD)
private val Danger = Color(0xFFFF8A80)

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

private enum class MediaFilter(val label: String, val mime: Array<String>) {
    ALL("Tümü", arrayOf("*/*")),
    PHOTO_VIDEO("Fotoğraf/Video", arrayOf("image/*", "video/*")),
    MUSIC("Müzik", arrayOf("audio/*")),
    DOC("Dosya", arrayOf("application/*", "text/*", "*/*"))
}

@Composable
private fun BoruHome() {
    val context = LocalContext.current
    val activity = context as ComponentActivity
    val scope = rememberCoroutineScope()
    val lifecycle = LocalLifecycleOwner.current.lifecycle

    var selectedTab by remember { mutableStateOf("Cihazlar") }
    var pickedName by remember { mutableStateOf<String?>(null) }
    var pickedUri by remember { mutableStateOf<Uri?>(null) }
    var pickedMime by remember { mutableStateOf<String?>(null) }
    var receiverUrl by remember { mutableStateOf("") }
    var pin by remember { mutableStateOf("") }
    var token by remember { mutableStateOf<String?>(null) }
    var status by remember { mutableStateOf("Aynı Wi-Fi'daki alıcılar otomatik aranıyor...") }
    var statusError by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var fallbackServer by remember { mutableStateOf<LocalCastServer?>(null) }
    var fallbackUrl by remember { mutableStateOf<String?>(null) }
    var receivers by remember { mutableStateOf(listOf<DiscoveredReceiver>()) }
    var discoveryOn by remember { mutableStateOf(true) }
    var autoSendOnPair by remember { mutableStateOf(true) }
    var filter by remember { mutableStateOf(MediaFilter.ALL) }

    val discovery = remember(discoveryOn) {
        ReceiverDiscovery(context) { list ->
            activity.runOnUiThread {
                receivers = list
                if (receiverUrl.isBlank() && list.isNotEmpty()) receiverUrl = list.first().url
                if (list.isNotEmpty() && !statusError) status = "${list.size} alıcı bulundu. PIN girip bağlanabilirsin."
            }
        }
    }

    fun restartDiscovery() {
        discovery.stop()
        if (discoveryOn) {
            discovery.start()
            status = "Aynı Wi-Fi'daki alıcılar aranıyor..."
            statusError = false
        } else {
            status = "Otomatik bulma kapalı."
            statusError = false
        }
    }

    DisposableEffect(lifecycle, discoveryOn) {
        val obs = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) restartDiscovery()
            if (event == Lifecycle.Event.ON_PAUSE) discovery.stop()
        }
        lifecycle.addObserver(obs)
        onDispose { lifecycle.removeObserver(obs); discovery.stop() }
    }

    fun setStatus(msg: String, err: Boolean = false) { status = msg; statusError = err }

    fun runBg(ok: (String) -> Unit = { setStatus(it) }, work: suspend () -> String) {
        busy = true; setStatus("İşlem yapılıyor...")
        scope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { work() } }
            busy = false
            result.onSuccess(ok).onFailure { setStatus(it.message ?: "Bilinmeyen hata", true) }
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        uri?.let {
            pickedUri = it
            pickedName = queryDisplayName(context, it) ?: it.lastPathSegment ?: "Seçilen dosya"
            pickedMime = context.contentResolver.getType(it)
            setStatus("İçerik seçildi: ${pickedName}")
            selectedTab = "Medya"
        }
    }

    fun launchPicker(f: MediaFilter) {
        filter = f
        picker.launch(f.mime)
    }

    fun doPair(andSend: Boolean = false) {
        val base = receiverUrl.trim()
        val p = pin.trim()
        if (base.isBlank()) { setStatus("Alıcı adresi gir veya listeden seç.", true); return }
        if (p.length != 6) { setStatus("PIN 6 haneli olmalı.", true); return }
        runBg(ok = { msg ->
            token = msg
            setStatus("Eşleşme başarılı. ${if (andSend && pickedUri != null) "İçerik gönderiliyor..." else "İçerik gönderebilirsin."}")
            if (andSend && pickedUri != null) {
                val uri = pickedUri!!
                runBg({ setStatus("Gönderildi: $it") }) {
                    val r = CastClient.upload(base, msg, context.contentResolver, uri)
                    r.name
                }
            }
        }) { CastClient.pair(base, p).token }
    }

    fun doSend() {
        val uri = pickedUri ?: run { setStatus("Önce içerik seç.", true); return }
        val base = receiverUrl.trim()
        val t = token ?: run { setStatus("Önce PIN ile eşleştir.", true); return }
        runBg({ setStatus("Gönderildi: $it") }) { CastClient.upload(base, t, context.contentResolver, uri).name }
    }

    fun startFallback() {
        val uri = pickedUri ?: run { setStatus("Önce içerik seç.", true); return }
        runBg({
            fallbackUrl = it
            setStatus("Tarayıcı aktarımı hazır. TV tarayıcısından adresi aç ve PIN gir.")
        }) {
            fallbackServer?.stop()
            val server = LocalCastServer(context.contentResolver, uri)
            server.start()
            fallbackServer = server
            findLocalIpv4()?.let { ip -> "http://$ip:8080/" } ?: "IP bulunamadı"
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
        LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            item { Header() }
            item { StatusCard(status, statusError, busy, receivers.size, isWifiConnected(context)) }
            when (selectedTab) {
                "Cihazlar" -> {
                    item { SectionTitle("BULUNAN ALICILAR") }
                    if (receivers.isEmpty()) item { EmptyCard("Alıcı bulunamadı", "TV'de BÖRÜ CAST Alıcısı açık ve aynı Wi-Fi'da olmalı. Otomatik bulma açıksa birkaç saniye bekle veya Yenile'ye bas.") }
                    items(receivers, key = { it.url }) { r ->
                        ReceiverCard(r, selected = receiverUrl == r.url, onSelect = { receiverUrl = r.url; setStatus("Alıcı seçildi: ${r.name}") })
                    }
                    item {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { restartDiscovery() }, enabled = !busy) { Icon(Icons.Rounded.Refresh, null); Spacer(Modifier.width(6.dp)); Text("Yenile") }
                            OutlinedButton(onClick = { selectedTab = "Ayarlar" }) { Icon(Icons.Rounded.Settings, null); Spacer(Modifier.width(6.dp)); Text("Ayarlar") }
                        }
                    }
                    item { PairCard(receiverUrl, { receiverUrl = it }, pin, { pin = it.filter(Char::isDigit).take(6) }, token != null, busy, onPair = { doPair(autoSendOnPair) }) }
                    item { QuickSendCard(pickedName, pickedUri != null, busy, token != null, onPick = { selectedTab = "Medya" }, onSend = { doSend() }) }
                }
                "Medya" -> {
                    item { SectionTitle("MEDYA / DOSYA") }
                    item { FeatureCard(Icons.Rounded.PhotoLibrary, "Fotoğraf ve video", "Galeriden seç") { launchPicker(MediaFilter.PHOTO_VIDEO) } }
                    item { FeatureCard(Icons.Rounded.MusicNote, "Müzik", "Ses dosyası seç") { launchPicker(MediaFilter.MUSIC) } }
                    item { FeatureCard(Icons.Rounded.FolderOpen, "Dosya gönder", "Belge veya başka dosya seç") { launchPicker(MediaFilter.DOC) } }
                    item { PickedCard(pickedName, pickedMime) }
                    item {
                        Button(onClick = { doSend() }, enabled = !busy && pickedUri != null && token != null, modifier = Modifier.fillMaxWidth().height(52.dp), colors = ButtonDefaults.buttonColors(containerColor = Cyan, contentColor = Ink)) {
                            Icon(Icons.Rounded.Send, null); Spacer(Modifier.width(8.dp)); Text("SEÇİLİ ALICIYA GÖNDER", fontWeight = FontWeight.Bold)
                        }
                    }
                    item {
                        Column(Modifier.fillMaxWidth().background(Panel, RoundedCornerShape(18.dp)).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text("Tarayıcı yedek aktarım", fontWeight = FontWeight.SemiBold)
                            Text("Alıcı uygulaması yoksa TV tarayıcısından açılacak yerel sunucu başlat.", color = Muted, fontSize = 13.sp)
                            Button(onClick = { startFallback() }, enabled = !busy && pickedUri != null) { Text("Tarayıcı aktarımını başlat") }
                            fallbackUrl?.let {
                                Text("Adres: $it", color = Cyan, fontWeight = FontWeight.SemiBold)
                                Text("PIN: ${fallbackServer?.pairingPin ?: ""}", color = Cyan)
                                TextButton(onClick = { fallbackServer?.stop(); fallbackServer = null; fallbackUrl = null; setStatus("Tarayıcı aktarımı durduruldu.") }) { Text("Durdur", color = Cyan) }
                            }
                        }
                    }
                }
                "Ayarlar" -> {
                    item { SectionTitle("AYARLAR") }
                    item { SettingSwitch("Aynı Wi-Fi'da alıcıları otomatik bul", "Açıkken NSD/multicast ile alıcılar taranır.", discoveryOn) { discoveryOn = it; restartDiscovery() } }
                    item { SettingSwitch("Eşleşince seçili içeriği gönder", "PIN eşleşmesi başarılı olursa seçili dosyayı otomatik gönderir.", autoSendOnPair) { autoSendOnPair = it } }
                    item {
                        Column(Modifier.fillMaxWidth().background(Panel, RoundedCornerShape(18.dp)).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Bağlantı durumu", fontWeight = FontWeight.SemiBold)
                            Text(if (isWifiConnected(context)) "Wi-Fi bağlı görünüyor." else "Wi-Fi bağlı görünmüyor. Aynı ağ gerekli.", color = if (isWifiConnected(context)) Cyan else Danger)
                            Text("Yerel IP: ${findLocalIpv4() ?: "bulunamadı"}", color = Muted)
                            OutlinedButton(onClick = { context.startActivity(Intent(Settings.ACTION_WIFI_SETTINGS)) }) { Text("Wi-Fi ayarlarını aç") }
                        }
                    }
                    item {
                        Column(Modifier.fillMaxWidth().background(Panel, RoundedCornerShape(18.dp)).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Uygulama", fontWeight = FontWeight.SemiBold)
                            Text("BÖRÜ CAST Sender", color = Muted)
                            Text("Sürüm: ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})", color = Muted)
                            Text("Alıcı adresi: ${receiverUrl.ifBlank { "seçilmedi" }}", color = Muted)
                            Text("Eşleşme: ${if (token != null) "aktif" else "yok"}", color = Muted)
                            OutlinedButton(onClick = { token = null; setStatus("Eşleşme temizlendi.") }) { Text("Eşleşmeyi temizle") }
                        }
                    }
                    item {
                        Column(Modifier.fillMaxWidth().background(Panel, RoundedCornerShape(18.dp)).padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("Notlar", fontWeight = FontWeight.SemiBold)
                            Text("• Otomatik bulma aynı Wi-Fi ağındaki BÖRÜ CAST Alıcısı içindir.", color = Muted, fontSize = 12.sp)
                            Text("• Medya gönderimi eşleşmiş alıcıya HTTP ile yapılır.", color = Muted, fontSize = 12.sp)
                            Text("• Ekran yansıtma/uzaktan kumanda henüz geliştirme aşamasındadır; test edilmeden tamamlandı sayılmaz.", color = Muted, fontSize = 12.sp)
                        }
                    }
                }
            }
            item { Text("Yerel Wi-Fi aktarımı • İnternet üzerinden gönderim yapılmaz", color = Muted, fontSize = 11.sp) }
        }
    }

    DisposableEffect(Unit) { onDispose { fallbackServer?.stop(); discovery.stop() } }
}

@Composable private fun Header() {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(46.dp).background(Brush.linearGradient(listOf(Cyan, Color(0xFF3477B9))), RoundedCornerShape(15.dp)), contentAlignment = Alignment.Center) { Icon(Icons.Rounded.Cast, null, tint = Ink) }
        Spacer(Modifier.width(12.dp))
        Column { Text("BÖRÜ CAST", fontSize = 22.sp, fontWeight = FontWeight.Black, letterSpacing = 1.5.sp); Text("Ekranını özgür bırak.", color = Muted, fontSize = 12.sp) }
    }
}

@Composable private fun StatusCard(status: String, err: Boolean, busy: Boolean, receivers: Int, wifi: Boolean) {
    Column(Modifier.fillMaxWidth().background(Panel, RoundedCornerShape(18.dp)).padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(if (err) Icons.Rounded.ErrorOutline else Icons.Rounded.Wifi, null, tint = if (err) Danger else Cyan)
            Spacer(Modifier.width(8.dp))
            Text(if (wifi) "Ağ hazır" else "Wi-Fi kontrol et", fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.weight(1f))
            if (busy) CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = Cyan)
        }
        Text(status, color = if (err) Danger else Muted, fontSize = 13.sp)
        Text("Bulunan alıcı: $receivers", color = Muted, fontSize = 12.sp)
    }
}

@Composable private fun SectionTitle(t: String) { Text(t, color = Muted, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp) }

@Composable private fun EmptyCard(title: String, msg: String) {
    Column(Modifier.fillMaxWidth().background(Panel, RoundedCornerShape(18.dp)).padding(16.dp)) {
        Text(title, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(4.dp))
        Text(msg, color = Muted, fontSize = 13.sp)
    }
}

@Composable private fun ReceiverCard(r: DiscoveredReceiver, selected: Boolean, onSelect: () -> Unit) {
    Row(Modifier.fillMaxWidth().background(if (selected) Color(0xFF1A3A47) else Panel, RoundedCornerShape(16.dp)).clickable(onClick = onSelect).padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Rounded.Tv, null, tint = Cyan)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) { Text(r.name, fontWeight = FontWeight.SemiBold); Text(r.url, color = Muted, fontSize = 12.sp) }
        if (selected) Icon(Icons.Rounded.CheckCircle, null, tint = Cyan)
    }
}

@Composable private fun PairCard(receiverUrl: String, onUrl: (String) -> Unit, pin: String, onPin: (String) -> Unit, paired: Boolean, busy: Boolean, onPair: () -> Unit) {
    Column(Modifier.fillMaxWidth().background(Panel, RoundedCornerShape(18.dp)).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Eşleştirme", fontWeight = FontWeight.SemiBold)
        OutlinedTextField(receiverUrl, onUrl, label = { Text("Alıcı adresi") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(pin, onPin, label = { Text("6 haneli PIN") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        Button(onClick = onPair, enabled = !busy, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = Cyan, contentColor = Ink)) {
            Text(if (paired) "YENİDEN EŞLEŞTİR" else "EŞLEŞTİR", fontWeight = FontWeight.Bold)
        }
    }
}

@Composable private fun QuickSendCard(pickedName: String?, hasPicked: Boolean, busy: Boolean, paired: Boolean, onPick: () -> Unit, onSend: () -> Unit) {
    Column(Modifier.fillMaxWidth().background(Panel, RoundedCornerShape(18.dp)).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Hızlı gönder", fontWeight = FontWeight.SemiBold)
        Text(pickedName ?: "Seçili içerik yok", color = Muted, fontSize = 13.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = onPick, enabled = !busy) { Text("İçerik seç") }
            Button(onClick = onSend, enabled = !busy && hasPicked && paired, colors = ButtonDefaults.buttonColors(containerColor = Cyan, contentColor = Ink)) { Text("Gönder") }
        }
    }
}

@Composable private fun PickedCard(name: String?, mime: String?) {
    Column(Modifier.fillMaxWidth().background(Panel, RoundedCornerShape(18.dp)).padding(16.dp)) {
        Text("Seçilen içerik", color = Muted, fontSize = 12.sp)
        Spacer(Modifier.height(4.dp))
        Text(name ?: "Henüz dosya seçilmedi", fontWeight = FontWeight.SemiBold)
        mime?.let { Text(it, color = Muted, fontSize = 12.sp) }
    }
}

@Composable private fun FeatureCard(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, subtitle: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().background(Panel, RoundedCornerShape(18.dp)).clickable(onClick = onClick).padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(48.dp).background(Panel2, RoundedCornerShape(14.dp)), contentAlignment = Alignment.Center) { Icon(icon, null, tint = Cyan) }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) { Text(title, fontWeight = FontWeight.Bold); Text(subtitle, color = Muted, fontSize = 12.sp) }
        Icon(Icons.Rounded.ChevronRight, null, tint = Muted)
    }
}

@Composable private fun SettingSwitch(title: String, subtitle: String, checked: Boolean, onChecked: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().background(Panel, RoundedCornerShape(18.dp)).padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) { Text(title, fontWeight = FontWeight.SemiBold); Text(subtitle, color = Muted, fontSize = 12.sp) }
        Switch(checked = checked, onCheckedChange = onChecked)
    }
}

private fun isWifiConnected(context: Context): Boolean {
    val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
        val net = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(net) ?: return false
        caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
    } else {
        @Suppress("DEPRECATION") cm.activeNetworkInfo?.type == ConnectivityManager.TYPE_WIFI
    }
}

private fun findLocalIpv4(): String? = try {
    NetworkInterface.getNetworkInterfaces().toList().flatMap { it.inetAddresses.toList() }
        .firstOrNull { !it.isLoopbackAddress && it is Inet4Address }?.hostAddress
} catch (_: Exception) { null }

private fun queryDisplayName(context: Context, uri: Uri): String? = try {
    context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
        if (c.moveToFirst()) c.getString(0) else null
    }
} catch (_: Exception) { null }
