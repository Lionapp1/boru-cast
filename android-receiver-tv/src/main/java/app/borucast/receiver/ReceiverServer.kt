package app.borucast.receiver

import android.content.Context
import fi.iki.elonen.NanoHTTPD
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.security.SecureRandom
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

class ReceiverServer(private val context: Context, port: Int = 8081) : NanoHTTPD("0.0.0.0", port) {
    private val random = SecureRandom()
    @Volatile var pairingPin: String = newPin()
        private set
    @Volatile private var pinExpiresAt = System.currentTimeMillis() + 5 * 60 * 1000L
    @Volatile private var pinUsed = false
    @Volatile private var pairedSession: String? = null
    private val files = ConcurrentHashMap<String, File>()
    @Volatile var onState: ((String, String?) -> Unit)? = null

    private fun newPin(): String = (100000 + random.nextInt(900000)).toString()

    private fun resetPin(reason: String) {
        pairingPin = newPin()
        pinExpiresAt = System.currentTimeMillis() + 5 * 60 * 1000L
        pinUsed = false
        pairedSession = null
        onState?.invoke(reason, null)
    }

    override fun serve(session: IHTTPSession): Response {
        if (System.currentTimeMillis() > pinExpiresAt) resetPin("PIN süresi doldu, yeni PIN üretildi")
        return try {
            when {
                session.uri == "/" -> newFixedLengthResponse(Response.Status.OK, "text/html; charset=utf-8", page())
                session.uri == "/pair" -> handlePair(session)
                session.uri == "/upload" && session.method == Method.POST -> handleUpload(session)
                session.uri.startsWith("/media/") -> handleMedia(session)
                session.uri.startsWith("/download/") -> handleMedia(session, download = true)
                session.uri == "/command" && session.method == Method.POST -> handleCommand(session)
                else -> newFixedLengthResponse(Response.Status.NOT_FOUND, "text/plain; charset=utf-8", "Bulunamadı")
            }
        } catch (e: Exception) {
            newFixedLengthResponse(Response.Status.INTERNAL_ERROR, "text/plain; charset=utf-8", e.message ?: "Hata")
        }
    }

    private fun handlePair(session: IHTTPSession): Response {
        val supplied = session.parameters["pin"]?.firstOrNull()
        if (supplied == null || supplied != pairingPin || pinUsed || System.currentTimeMillis() > pinExpiresAt) {
            return json(Response.Status.FORBIDDEN, JSONObject().put("error", "PIN geçersiz, kullanılmış veya süresi dolmuş"))
        }
        pinUsed = true
        pairedSession = UUID.randomUUID().toString()
        onState?.invoke("Telefon eşleşti", null)
        return json(Response.Status.OK, JSONObject().put("token", pairedSession))
    }

    private fun handleUpload(session: IHTTPSession): Response {
        if (!isPaired(session)) return forbidden()
        val body = HashMap<String, String>()
        session.parseBody(body)
        val tmpPath = body["file"] ?: return json(Response.Status.BAD_REQUEST, JSONObject().put("error", "Dosya bulunamadı"))
        val uploaded = File(tmpPath)
        val originalName = session.parameters["name"]?.firstOrNull() ?: "dosya"
        val id = UUID.randomUUID().toString()
        val dest = File(context.cacheDir, "recv-$id-${sanitize(originalName)}")
        uploaded.copyTo(dest, overwrite = true)
        files[id] = dest
        val mime = session.parameters["mime"]?.firstOrNull() ?: "application/octet-stream"
        onState?.invoke("İçerik alındı", originalName)
        return json(Response.Status.OK, JSONObject().put("id", id).put("name", originalName).put("mime", mime))
    }

    private fun handleMedia(session: IHTTPSession, download: Boolean = false): Response {
        if (!isPaired(session)) return forbidden()
        val id = session.uri.substringAfterLast("/")
        val file = files[id] ?: return newFixedLengthResponse(Response.Status.NOT_FOUND, "text/plain; charset=utf-8", "Dosya yok")
        val mime = session.parameters["mime"]?.firstOrNull() ?: guessMime(file.name)
        val stream = FileInputStream(file)
        return newChunkedResponse(Response.Status.OK, mime, stream).apply {
            addHeader("Cache-Control", "no-store")
            addHeader("X-Content-Type-Options", "nosniff")
            addHeader("Content-Disposition", if (download) "attachment; filename=\"${file.name.substringAfter('-', file.name)}\"" else "inline")
        }
    }

    private fun handleCommand(session: IHTTPSession): Response {
        if (!isPaired(session)) return forbidden()
        val body = HashMap<String, String>()
        session.parseBody(body)
        val raw = body["postData"] ?: "{}"
        val cmd = runCatching { JSONObject(raw).optString("command") }.getOrDefault("")
        onState?.invoke("Komut alındı: ${cmd.ifBlank { "bilinmiyor" }} (uygulanmadı)", null)
        return json(Response.Status.NOT_IMPLEMENTED, JSONObject().put("ok", false).put("command", cmd).put("error", "Uzaktan komutlar bu sürümde henüz uygulanmadı"))
    }

    private fun isPaired(session: IHTTPSession): Boolean = pairedSession != null && session.parameters["token"]?.firstOrNull() == pairedSession
    private fun forbidden() = json(Response.Status.FORBIDDEN, JSONObject().put("error", "Önce PIN ile eşleşme gerekli"))
    private fun json(status: Response.Status, obj: JSONObject) = newFixedLengthResponse(status, "application/json; charset=utf-8", obj.toString())
    private fun sanitize(name: String): String = name.replace(Regex("[^A-Za-z0-9._-]"), "_").take(80).ifBlank { "dosya" }
    private fun guessMime(name: String): String = when {
        name.endsWith(".jpg", true) || name.endsWith(".jpeg", true) -> "image/jpeg"
        name.endsWith(".png", true) -> "image/png"
        name.endsWith(".mp4", true) -> "video/mp4"
        name.endsWith(".mp3", true) -> "audio/mpeg"
        name.endsWith(".pdf", true) -> "application/pdf"
        else -> "application/octet-stream"
    }

    private fun page(): String = """<!doctype html><html lang=tr><head><meta charset=utf-8><meta name=viewport content="width=device-width,initial-scale=1"><title>BÖRÜ CAST Alıcı</title>
<style>*{box-sizing:border-box}body{margin:0;background:#080d18;color:#f4f7fb;font:16px system-ui;min-height:100vh;display:grid;place-items:center;padding:20px}main{width:min(900px,100%);background:#141e30;border:1px solid #26374e;border-radius:24px;padding:24px}h1{margin:0;color:#59d9e8}p{color:#9eacc0}.row{display:flex;gap:10px;flex-wrap:wrap;margin:14px 0}input,button{padding:12px 14px;border-radius:12px;border:1px solid #42536c;background:#080d18;color:#fff;font-size:16px}button{background:#59d9e8;color:#06131c;font-weight:800;border:0;cursor:pointer}#stage{min-height:220px;background:#05080e;border-radius:16px;display:grid;place-items:center;overflow:hidden}video,img,audio{max-width:100%;max-height:65vh}#status{min-height:22px;color:#ffb4ab}</style></head>
<body><main><h1>BÖRÜ CAST Alıcı</h1><p>Telefondaki PIN'i gir. Eşleştikten sonra medya/dosya gönderebilirsin.</p>
<div class=row><input id=pin placeholder="6 haneli PIN" maxlength=6 inputmode=numeric><button id=pair>Eşleştir</button></div>
<div id=status></div>
<section id=panel hidden>
  <div class=row><input id=file type=file><button id=upload>Gönder</button></div>
  <div id=name></div><div id=stage>İçerik bekleniyor</div>
  <div class=row><a id=dl><button type=button>İndir</button></a></div>
</section>
<script>
let token='';const q=id=>document.getElementById(id);const auth=p=>p+(p.includes('?')?'&':'?')+'token='+encodeURIComponent(token);
q('pair').onclick=async()=>{q('status').textContent='Eşleştiriliyor...';try{const r=await fetch('/pair?pin='+encodeURIComponent(q('pin').value));const j=await r.json();if(!r.ok)throw new Error(j.error||'Hata');token=j.token;q('panel').hidden=false;q('status').textContent='Eşleşti.'}catch(e){q('status').textContent=e.message}};
q('upload').onclick=async()=>{const f=q('file').files[0];if(!f)return;const fd=new FormData();fd.append('file',f);q('status').textContent='Yükleniyor...';const r=await fetch(auth('/upload')+'&name='+encodeURIComponent(f.name)+'&mime='+encodeURIComponent(f.type||'application/octet-stream'),{method:'POST',body:fd});const j=await r.json();if(!r.ok){q('status').textContent=j.error||'Hata';return;}q('name').textContent=j.name;const src=auth('/media/'+j.id)+'&mime='+encodeURIComponent(j.mime);const stage=q('stage');let el;if(j.mime.startsWith('image/')){el=document.createElement('img');el.alt=j.name}else if(j.mime.startsWith('video/')){el=document.createElement('video');el.controls=true;el.autoplay=true}else if(j.mime.startsWith('audio/')){el=document.createElement('audio');el.controls=true;el.autoplay=true}else{stage.textContent='Önizleme yok, indirebilirsin.';el=null}if(el){el.src=src;stage.replaceChildren(el)}q('dl').href=auth('/download/'+j.id)+'&mime='+encodeURIComponent(j.mime);q('status').textContent='Alındı.'};
</script></main></body></html>"""
}
