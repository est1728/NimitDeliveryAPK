package com.nimit.delivery.ui

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.webkit.GeolocationPermissions
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.core.content.pm.PackageInfoCompat
import com.nimit.delivery.data.Session
import org.json.JSONObject

/**
 * "ร่างกายชั่วคราว" ของหน้าที่ยังไม่ได้แปลงเป็นแอป: เปิดหน้าเว็บไซต์จริงในแอป ไม่เด้งออกไปเบราว์เซอร์
 * มีป้ายกำกับชัดเจนว่าหน้านี้ยังเป็นเว็บไซต์ (บอกชื่อไฟล์หน้า) เพื่อให้รู้ว่าหน้าไหนยังไม่ได้ทำเป็นแอป
 * ข้อมูลล็อกอิน/ที่อยู่ของแอปจะถูกใส่ให้เว็บอัตโนมัติ (localStorage) เว็บจึงรู้ว่าเป็นใคร
 */
private const val WEB_SHELL_BASE = "https://nimitdelivery.vercel.app"
private val WS_BLUE = Color(0xFF0C4AA6)
private val WS_BLUE_DARK = Color(0xFF083570)
private val WS_AMBER = Color(0xFFF59E0B)

private val WEB_TITLES = mapOf(
    "proxy.html" to "ฝากซื้อ / ฝากส่ง",
    "orders.html" to "ออเดอร์ของฉัน",
    "review.html" to "รีวิว",
)

private fun storageScript(session: Session, prefs: SharedPreferences): String {
    val sb = StringBuilder("try{")
    fun put(k: String, v: String?) {
        if (v != null) sb.append("localStorage.setItem(").append(JSONObject.quote(k)).append(",").append(JSONObject.quote(v)).append(");")
    }
    put("customerPhone", session.customerPhone); put("customerData", session.customerData)
    put("addresses", session.addresses); put("defaultAddress", session.defaultAddress); put("cart", session.cart)
    put("currentGroupId", prefs.getString("currentGroupId", null)); put("currentOrderDocs", prefs.getString("currentOrderDocs", null))
    sb.append("}catch(e){}")
    return sb.toString()
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun WebPageScreen(session: Session, path: String, onBack: () -> Unit, onHome: () -> Unit) {
    val ctx = LocalContext.current
    val prefs = remember { ctx.getSharedPreferences("nimit", Context.MODE_PRIVATE) }
    val file = path.substringBefore('?').substringAfterLast('/')
    val title = WEB_TITLES[file] ?: file.removeSuffix(".html")
    var progress by remember { mutableIntStateOf(0) }
    var failed by remember { mutableStateOf(false) }
    var web by remember { mutableStateOf<WebView?>(null) }
    var geoCb by remember { mutableStateOf<Pair<String, GeolocationPermissions.Callback>?>(null) }
    val locLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        geoCb?.let { (origin, cb) -> cb.invoke(origin, ok, false) }
        geoCb = null
    }
    val url = remember(path) { WEB_SHELL_BASE + "/" + path.trimStart('/') }

    BackHandler { val w = web; if (w != null && w.canGoBack()) w.goBack() else onBack() }
    DisposableEffect(Unit) { onDispose { web?.destroy(); web = null } }

    Column(Modifier.fillMaxSize().background(Color.White)) {
        Row(
            Modifier.fillMaxWidth().background(Brush.linearGradient(listOf(WS_BLUE, WS_BLUE_DARK))).statusBarsPadding().padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(Modifier.size(38.dp).clip(RoundedCornerShape(12.dp)).background(Color.White.copy(alpha = 0.18f)).clickable {
                val w = web; if (w != null && w.canGoBack()) w.goBack() else onBack()
            }, contentAlignment = Alignment.Center) { PathIcon("M19 12H5M12 5l-7 7 7 7", Color.White, 20.dp, stroke = true) }
            Spacer(Modifier.width(12.dp))
            Text(title, fontSize = 17.sp, fontWeight = FontWeight.ExtraBold, color = Color.White, modifier = Modifier.weight(1f), maxLines = 1)
        }
        // ป้ายกำกับ: หน้านี้ยังเป็นเว็บไซต์ (ยังไม่ได้ทำเป็นแอป)
        Row(Modifier.fillMaxWidth().background(Color(0xFFFFF7E6)).padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("เว็บไซต์", fontSize = 10.5.sp, fontWeight = FontWeight.ExtraBold, color = Color.White,
                modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(WS_AMBER).padding(horizontal = 8.dp, vertical = 2.dp))
            Spacer(Modifier.width(8.dp))
            Text("หน้านี้ยังเป็นเว็บไซต์ในแอป ($file) กำลังแปลงเป็นแอป", fontSize = 11.5.sp, color = Color(0xFF92600A), modifier = Modifier.weight(1f), maxLines = 1)
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { c ->
                    WebView(c).apply {
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        settings.setGeolocationEnabled(true)
                        settings.mediaPlaybackRequiresUserGesture = true
                        val build = try { PackageInfoCompat.getLongVersionCode(c.packageManager.getPackageInfo(c.packageName, 0)) } catch (_: Exception) { 0L }
                        settings.userAgentString = settings.userAgentString + " NimitApp/" + build
                        webViewClient = object : WebViewClient() {
                            override fun onPageStarted(v: WebView, u: String?, f: Bitmap?) {
                                failed = false
                                v.evaluateJavascript(storageScript(session, prefs), null)
                            }
                            override fun shouldOverrideUrlLoading(v: WebView, req: WebResourceRequest): Boolean {
                                val u = req.url
                                if (u.host == "nimitdelivery.vercel.app") {
                                    val p = u.path.orEmpty()
                                    if (p == "/" || p.endsWith("/shops.html") || p.endsWith("/index.html")) { onHome(); return true }
                                    return false
                                }
                                try { c.startActivity(Intent(Intent.ACTION_VIEW, u).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) {}
                                return true
                            }
                            override fun onReceivedError(v: WebView, req: WebResourceRequest, err: WebResourceError) {
                                if (req.isForMainFrame) failed = true
                            }
                        }
                        webChromeClient = object : WebChromeClient() {
                            override fun onProgressChanged(v: WebView, p: Int) { progress = p }
                            override fun onGeolocationPermissionsShowPrompt(origin: String, callback: GeolocationPermissions.Callback) {
                                if (ContextCompat.checkSelfPermission(c, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) callback.invoke(origin, true, false)
                                else { geoCb = origin to callback; locLauncher.launch(Manifest.permission.ACCESS_FINE_LOCATION) }
                            }
                        }
                        web = this
                        loadUrl(url)
                    }
                }
            )
            if (progress in 1..99) LinearProgressIndicator(progress = { progress / 100f }, modifier = Modifier.fillMaxWidth().align(Alignment.TopCenter))
            if (failed) Column(Modifier.fillMaxSize().background(Color.White).padding(24.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                Text("โหลดหน้านี้ไม่สำเร็จ", fontSize = 16.sp, fontWeight = FontWeight.ExtraBold, color = Color(0xFF0F172A), textAlign = TextAlign.Center)
                Text("ตรวจสอบอินเทอร์เน็ตแล้วลองใหม่", fontSize = 13.sp, color = Color(0xFF64748B), modifier = Modifier.padding(top = 6.dp), textAlign = TextAlign.Center)
                Text("ลองใหม่", fontSize = 14.sp, fontWeight = FontWeight.ExtraBold, color = Color.White,
                    modifier = Modifier.padding(top = 16.dp).clip(RoundedCornerShape(14.dp)).background(WS_BLUE).clickable { failed = false; web?.loadUrl(url) }.padding(horizontal = 26.dp, vertical = 12.dp))
            }
        }
    }
}
