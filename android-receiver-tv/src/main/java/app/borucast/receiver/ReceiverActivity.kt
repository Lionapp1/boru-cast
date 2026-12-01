package app.borucast.receiver

import android.graphics.Bitmap
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import kotlinx.coroutines.delay
import java.net.Inet4Address
import java.net.NetworkInterface

private val Ink = Color(0xFF090D18)
private val Panel = Color(0xFF151D2D)
private val Cyan = Color(0xFF59D9E8)
private val Muted = Color(0xFF9AA8BD)

class ReceiverActivity : ComponentActivity() {
    private var server: ReceiverServer? = null
    private var nsd: NsdPublisher? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = android.graphics.Color.rgb(9, 13, 24)
        window.navigationBarColor = android.graphics.Color.rgb(9, 13, 24)
        val srv = ReceiverServer(this)
        srv.start()
        server = srv
        nsd = NsdPublisher(this, 8081).also { it.register() }
        setContent { ReceiverScreen(srv) }
    }

    override fun onDestroy() {
        nsd?.unregister()
        server?.stop()
        super.onDestroy()
    }
}

@Composable
private fun ReceiverScreen(server: ReceiverServer) {
    var pin by remember { mutableStateOf(server.pairingPin) }
    var url by remember { mutableStateOf(findLocalIpv4()?.let { "http://$it:8081" } ?: "Ağ bulunamadı") }
    var status by remember { mutableStateOf("Aynı Wi-Fi'daki telefondan bağlanmayı bekliyor") }
    var lastMedia by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(server) {
        server.onState = { s, media ->
            status = s
            if (media != null) lastMedia = media
            pin = server.pairingPin
        }
    }
    LaunchedEffect(Unit) {
        while (true) {
            url = findLocalIpv4()?.let { "http://$it:8081" } ?: "Ağ bulunamadı"
            pin = server.pairingPin
            delay(3000)
        }
    }

    MaterialTheme(colorScheme = darkColorScheme(primary = Cyan, background = Ink, surface = Panel, onBackground = Color.White, onSurface = Color.White)) {
        Box(Modifier.fillMaxSize().background(Ink).padding(28.dp)) {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Text("BÖRÜ CAST", fontSize = 34.sp, fontWeight = FontWeight.Black, color = Cyan, letterSpacing = 2.sp)
                Text("TV Alıcısı", color = Muted, fontSize = 18.sp)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                    Column(Modifier.weight(1f).background(Panel, RoundedCornerShape(22.dp)).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("PIN", color = Muted, fontWeight = FontWeight.Bold)
                        Text(pin, fontSize = 52.sp, fontWeight = FontWeight.Black, letterSpacing = 6.sp)
                        Text("Telefondaki BÖRÜ CAST uygulamasında bu PIN'i gir", color = Muted)
                        Spacer(Modifier.height(12.dp))
                        createQrBitmap(url)?.let {
                            Image(it.asImageBitmap(), "QR", Modifier.size(220.dp).background(Color.White, RoundedCornerShape(12.dp)).padding(8.dp))
                        }
                        Spacer(Modifier.height(8.dp))
                        Text(url, color = Cyan, fontWeight = FontWeight.SemiBold)
                    }
                    Column(Modifier.weight(1f).background(Panel, RoundedCornerShape(22.dp)).padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("Durum", color = Muted, fontWeight = FontWeight.Bold)
                        Text(status, fontSize = 24.sp, fontWeight = FontWeight.SemiBold)
                        lastMedia?.let { Text("Son içerik: $it", color = Muted) }
                        Text("• Telefon ve TV aynı Wi-Fi ağında olmalı.", color = Muted)
                        Text("• Gönderici uygulama aynı ağdaysa alıcıyı otomatik bulabilir.", color = Muted)
                        Text("• PIN 5 dakika geçerlidir ve tek kullanımlıktır.", color = Muted)
                        Text("• Ekran yansıtma ve tam uzaktan kumanda henüz geliştirme aşamasındadır.", color = Muted)
                    }
                }
            }
        }
    }
}

private fun findLocalIpv4(): String? = try {
    NetworkInterface.getNetworkInterfaces().toList().flatMap { it.inetAddresses.toList() }
        .firstOrNull { !it.isLoopbackAddress && it is Inet4Address }?.hostAddress
} catch (_: Exception) { null }

private fun createQrBitmap(value: String): Bitmap? = try {
    val matrix = QRCodeWriter().encode(value, BarcodeFormat.QR_CODE, 512, 512)
    Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888).also { bmp ->
        for (x in 0 until 512) for (y in 0 until 512) bmp.setPixel(x, y, if (matrix[x, y]) android.graphics.Color.BLACK else android.graphics.Color.WHITE)
    }
} catch (_: Exception) { null }
