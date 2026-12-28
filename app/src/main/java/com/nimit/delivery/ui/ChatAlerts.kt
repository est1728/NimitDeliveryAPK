package com.nimit.delivery.ui

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.RemoteInput
import com.google.firebase.firestore.DocumentChange
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.SetOptions
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.sin
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import org.json.JSONObject

/*
 * แจ้งเตือนแชทสำหรับแอปแอดมินและไรเดอร์
 *  - ฟังเอกสาร chats ที่ unread_<role> > 0 ถ้าตัวนับเพิ่ม = มีข้อความใหม่จากอีกฝั่ง
 *  - เล่นเสียงที่เลือกไว้ + แบนเนอร์ในแอป (ตอบได้ในตัว) หรือแจ้งเตือนของระบบ (ตอบได้จากแถบแจ้งเตือน) ถ้าแอปไม่ได้เปิดอยู่
 *  - ถ้าเปิดหน้าแชทของออเดอร์นั้นอยู่ ไม่ส่งเสียงและไม่ขึ้นแจ้งเตือน
 */

private val CA_P = Color(0xFF0C4AA6)
private val CA_T = Color(0xFF0F172A)
private val CA_S = Color(0xFF64748B)
private val CA_G = Color(0xFFF1F5F9)
private val CA_LINE = Color(0xFFE2E8F0)

private fun caRoleLabel(r: String) = when (r) { "customer" -> "ลูกค้า"; "rider" -> "ไรเดอร์"; "admin" -> "แอดมิน"; else -> r }

object ChatAlerts {
    class Item(val orderId: String, val title: String, val text: String, val seq: Long)

    /** รายการแบนเนอร์ที่แสดงอยู่ (ออเดอร์ละ 1 รายการ ข้อความล่าสุดแทนของเดิม) */
    val items = mutableStateListOf<Item>()

    /** ขอให้แอปเปิดหน้าแชทของออเดอร์นี้ (ตั้งจากแบนเนอร์/แจ้งเตือน แล้วหน้า Nav ของแต่ละแอปรับไปเปิด) */
    val openRequest = mutableStateOf<String?>(null)

    /** ออเดอร์ที่หน้าแชทเปิดอยู่ตอนนี้ */
    @Volatile var viewingChat: String? = null

    /** จำนวนหน้าจอของแอปที่มองเห็นอยู่ (0 = แอปอยู่เบื้องหลัง) */
    @Volatile var visible: Int = 0

    @Volatile var iconRes: Int = 0
    private var seq = 0L

    fun appVisible(): Boolean = visible > 0
    fun notifId(orderId: String): Int = ("chat_" + orderId).hashCode()
    fun icon(ctx: Context): Int = if (iconRes != 0) iconRes else ctx.applicationInfo.icon

    fun push(it: Item) {
        val i = items.indexOfFirst { x -> x.orderId == it.orderId }
        if (i >= 0) items.removeAt(i)
        items.add(0, it)
        while (items.size > 3) items.removeAt(items.size - 1)
    }

    fun nextSeq(): Long { seq += 1; return seq }

    /** ล้างแบนเนอร์และแจ้งเตือนของระบบของออเดอร์นี้ (เช่น ตอนเปิดหน้าแชท) */
    fun clear(ctx: Context, orderId: String) {
        val i = items.indexOfFirst { x -> x.orderId == orderId }
        if (i >= 0) items.removeAt(i)
        try { NotificationManagerCompat.from(ctx).cancel(notifId(orderId)) } catch (e: Exception) { }
    }

    /** อ่าน extra จาก Intent ที่เปิดแอป (แตะแจ้งเตือน) แล้วขอเปิดหน้าแชท */
    fun handleIntent(intent: Intent?) {
        val id: String = intent?.getStringExtra("chatOrderId") ?: return
        if (id.isNotEmpty()) openRequest.value = id
        intent?.removeExtra("chatOrderId")
    }

    fun ensureChannel(ctx: Context) {
        if (Build.VERSION.SDK_INT < 26) return
        val ch = NotificationChannel("chat_alert", "ข้อความแชท", NotificationManager.IMPORTANCE_HIGH)
        ch.setSound(null, null)   // เสียงดังมาจากตัวเล่นของแอป (เลือกเสียงได้ในหน้าตั้งค่า)
        ch.enableVibration(true)
        ctx.getSystemService(NotificationManager::class.java).createNotificationChannel(ch)
    }

    /** แจ้งเตือนของระบบ มีช่องพิมพ์ตอบในแถบแจ้งเตือน */
    fun postSystem(ctx: Context, role: String, it: Item) {
        ensureChannel(ctx)
        val nid: Int = notifId(it.orderId)
        val open: Intent = (ctx.packageManager.getLaunchIntentForPackage(ctx.packageName) ?: Intent())
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            .putExtra("chatOrderId", it.orderId)
        val openPi: PendingIntent = PendingIntent.getActivity(ctx, nid, open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val ri: RemoteInput = RemoteInput.Builder("reply").setLabel("พิมพ์ตอบ...").build()
        val ri2: Intent = Intent(ctx, ChatReplyReceiver::class.java).putExtra("orderId", it.orderId).putExtra("role", role).putExtra("nid", nid)
        val flags: Int = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
        val replyPi: PendingIntent = PendingIntent.getBroadcast(ctx, nid, ri2, flags)
        val act: NotificationCompat.Action = NotificationCompat.Action.Builder(icon(ctx), "ตอบ", replyPi)
            .addRemoteInput(ri).setAllowGeneratedReplies(true).build()
        val n = NotificationCompat.Builder(ctx, "chat_alert")
            .setSmallIcon(icon(ctx)).setColor(0xFF0C4AA6.toInt())
            .setContentTitle(it.title).setContentText(it.text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(it.text))
            .setPriority(NotificationCompat.PRIORITY_HIGH).setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setVibrate(longArrayOf(0, 300, 150, 300)).setAutoCancel(true)
            .setContentIntent(openPi).addAction(act).build()
        try { NotificationManagerCompat.from(ctx).notify(nid, n) } catch (e: SecurityException) { }
    }
}

/** ข้อมูลออเดอร์ที่ใช้แสดงหัวแจ้งเตือน */
class ChatOrder(val code: String, val customer: String)

/** ตัวฟังข้อความใหม่ของ role นี้ (admin | rider) provider ใช้ดึงออเดอร์ที่เกี่ยวข้องตอนนี้ */
class ChatWatcher(private val ctx: Context, private val role: String, private val iconRes: Int, private val provider: () -> Map<String, ChatOrder>) {
    private val db: FirebaseFirestore get() = FirebaseFirestore.getInstance()
    private val last = HashMap<String, Int>()
    private var reg: ListenerRegistration? = null
    private var primed = false
    private val scope = CoroutineScope(Dispatchers.Main)

    fun start() {
        stop()
        ChatAlerts.iconRes = iconRes
        primed = false
        reg = db.collection("chats").whereGreaterThan("unread_$role", 0).addSnapshotListener { snap, _ ->
            if (snap == null) return@addSnapshotListener
            val first: Boolean = !primed
            primed = true
            for (c in snap.documentChanges) {
                val id: String = c.document.id
                if (c.type == DocumentChange.Type.REMOVED) { last.remove(id); continue }
                val n: Int = (c.document.getLong("unread_$role") ?: 0L).toInt()
                val prev: Int = last[id] ?: 0
                last[id] = n
                if (first || n <= prev) continue
                if (ChatAlerts.viewingChat == id) continue
                val info: ChatOrder = provider()[id] ?: continue
                alertFor(id, info)
            }
        }
    }

    fun stop() {
        reg?.remove(); reg = null
        last.clear()
    }

    private fun alertFor(id: String, info: ChatOrder) {
        scope.launch {
            try {
                val q = db.collection("chats").document(id).collection("messages").orderBy("timestamp", Query.Direction.DESCENDING).limit(1).get().await()
                val m = q.documents.firstOrNull() ?: return@launch
                val sender: String = m.getString("sender") ?: ""
                if (sender == role) return@launch
                if (ChatAlerts.viewingChat == id) return@launch
                val type: String = m.getString("type") ?: "text"
                val text: String = when (type) {
                    "image" -> if (m.getBoolean("sticker") == true) "ส่งสติกเกอร์" else "ส่งรูปภาพ"
                    "audio" -> "ส่งข้อความเสียง"
                    else -> m.getString("content") ?: ""
                }
                val who: String = if (sender == "customer") info.customer.ifEmpty { "ลูกค้า" } else (m.getString("senderName") ?: "").ifEmpty { caRoleLabel(sender) }
                val item = ChatAlerts.Item(id, who + " · " + info.code, text, ChatAlerts.nextSeq())
                ChatSound.play(ctx)
                if (ChatAlerts.appVisible()) ChatAlerts.push(item) else ChatAlerts.postSystem(ctx, role, item)
            } catch (e: Exception) { }
        }
    }
}

/** ส่งข้อความแชทจากแบนเนอร์/แจ้งเตือน (ใช้รูปแบบข้อมูลเดียวกับหน้าแชท) */
object ChatSend {
    private const val WEB = "https://nimitdelivery.vercel.app"

    suspend fun send(orderId: String, role: String, text: String): Boolean {
        val t: String = text.trim()
        if (t.isEmpty() || orderId.isEmpty()) return false
        return try {
            val db = FirebaseFirestore.getInstance()
            db.collection("chats").document(orderId).collection("messages").add(
                mapOf("sender" to role, "senderName" to caRoleLabel(role), "type" to "text", "content" to t, "timestamp" to FieldValue.serverTimestamp(), "readBy" to listOf(role))
            ).await()
            val upd = mutableMapOf<String, Any>("lastMessage" to t, "lastTime" to FieldValue.serverTimestamp(), "unread_$role" to 0)
            listOf("customer", "rider", "admin").forEach { r -> if (r != role) upd["unread_$r"] = FieldValue.increment(1) }
            db.collection("chats").document(orderId).set(upd, SetOptions.merge()).await()
            notifyCustomer(db, orderId, role, t)
            true
        } catch (e: Exception) { false }
    }

    /** แจ้งลูกค้าเจ้าของออเดอร์ (เหมือนที่หน้าแชททำ) พลาดได้ไม่กระทบการส่ง */
    private suspend fun notifyCustomer(db: FirebaseFirestore, orderId: String, role: String, preview: String) {
        try {
            val o = db.collection("orders").document(orderId).get().await().data ?: return
            val phone: String = (o["customer"] as? Map<*, *>)?.get("phone") as? String ?: return
            val tk: String = db.collection("fcmTokens").document(phone + "_customer").get().await().getString("token")?.takeIf { it.isNotEmpty() } ?: return
            val body = JSONObject().put("title", "💬 ข้อความใหม่: " + caRoleLabel(role)).put("body", preview).put("token", tk)
                .put("url", "/chat.html?orderId=$orderId&role=customer").put("orderDocId", orderId).put("route", "track/$orderId")
            kotlinx.coroutines.withContext(Dispatchers.IO) {
                val c = URL("$WEB/api/send-order-notification").openConnection() as HttpURLConnection
                c.requestMethod = "POST"; c.setRequestProperty("Content-Type", "application/json"); c.doOutput = true
                c.outputStream.use { it.write(body.toString().toByteArray()) }; c.responseCode; c.disconnect()
            }
        } catch (e: Exception) { }
    }
}

/** รับข้อความที่พิมพ์ตอบจากแถบแจ้งเตือน */
class ChatReplyReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val id: String = intent.getStringExtra("orderId") ?: return
        val role: String = intent.getStringExtra("role") ?: return
        val nid: Int = intent.getIntExtra("nid", ChatAlerts.notifId(id))
        val text: String = RemoteInput.getResultsFromIntent(intent)?.getCharSequence("reply")?.toString()?.trim().orEmpty()
        if (text.isEmpty()) return
        val app: Context = ctx.applicationContext
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            val ok: Boolean = ChatSend.send(id, role, text)
            try {
                val nm = NotificationManagerCompat.from(app)
                if (ok) nm.cancel(nid)
                else {
                    ChatAlerts.ensureChannel(app)
                    nm.notify(nid, NotificationCompat.Builder(app, "chat_alert").setSmallIcon(ChatAlerts.icon(app))
                        .setContentTitle("ส่งข้อความไม่สำเร็จ").setContentText("แตะเพื่อเปิดแชทแล้วลองใหม่").setAutoCancel(true).build())
                }
            } catch (e: SecurityException) { }
            pending.finish()
        }
    }
}

/** ติดตามจำนวนหน้าจอที่มองเห็นอยู่ ใช้ตัดสินว่าจะขึ้นแบนเนอร์ในแอปหรือแจ้งเตือนของระบบ */
fun registerChatVisibility(app: Application) {
    app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
        override fun onActivityCreated(a: android.app.Activity, b: android.os.Bundle?) {}
        override fun onActivityStarted(a: android.app.Activity) { ChatAlerts.visible = ChatAlerts.visible + 1 }
        override fun onActivityResumed(a: android.app.Activity) {}
        override fun onActivityPaused(a: android.app.Activity) {}
        override fun onActivityStopped(a: android.app.Activity) { ChatAlerts.visible = maxOf(0, ChatAlerts.visible - 1) }
        override fun onActivitySaveInstanceState(a: android.app.Activity, b: android.os.Bundle) {}
        override fun onActivityDestroyed(a: android.app.Activity) {}
    })
}

// ───────── เสียงแจ้งเตือนแชท: ให้เลือกได้ ─────────
object ChatSound {
    class Opt(val id: Int, val label: String)
    val options: List<Opt> = listOf(Opt(1, "ติ๊ง"), Opt(2, "ป๊อป"), Opt(3, "สองโน้ต"), Opt(4, "ระฆังเบา"), Opt(0, "ปิดเสียง"))
    private const val SR = 22050
    private val main = Handler(Looper.getMainLooper())

    private fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences("nimit_chat_alert", Context.MODE_PRIVATE)
    fun selected(ctx: Context): Int = prefs(ctx).getInt("sound", 1)
    fun select(ctx: Context, id: Int) { prefs(ctx).edit().putInt("sound", id).apply() }

    private fun bell(notes: List<Pair<Double, Double>>, decay: Double, harm: Double): ShortArray {
        var total = 0
        for (n in notes) total += (n.second * SR).toInt()
        val out = ShortArray(total)
        var pos = 0
        for (n in notes) {
            val len: Int = (n.second * SR).toInt()
            for (i in 0 until len) {
                val t: Double = i.toDouble() / SR
                val env: Double = exp(-decay * t / n.second) * min(1.0, t / 0.004)
                val v: Double = sin(2 * PI * n.first * t) * (1.0 - harm) + sin(2 * PI * n.first * 2 * t) * harm
                out[pos + i] = (v * env * 0.8 * 32767).toInt().toShort()
            }
            pos += len
        }
        return out
    }

    private fun pop(): ShortArray {
        val len: Int = (0.14 * SR).toInt()
        val out = ShortArray(len)
        var phase = 0.0
        for (i in 0 until len) {
            val t: Double = i.toDouble() / SR
            val f: Double = 420.0 + 900.0 * (t / 0.14)
            phase += 2 * PI * f / SR
            val env: Double = exp(-9.0 * t) * min(1.0, t / 0.003)
            out[i] = (sin(phase) * env * 0.85 * 32767).toInt().toShort()
        }
        return out
    }

    private fun pcm(id: Int): ShortArray = when (id) {
        2 -> pop()
        3 -> bell(listOf(880.0 to 0.14, 1175.0 to 0.30), 4.5, 0.18)
        4 -> bell(listOf(659.0 to 0.55), 3.2, 0.30)
        else -> bell(listOf(1318.5 to 0.32), 5.0, 0.22)
    }

    /** เล่น 1 ครั้ง (id = 0 ปิดเสียง) */
    fun play(ctx: Context, id: Int = selected(ctx)) {
        if (id == 0) return
        try {
            val data: ShortArray = pcm(id)
            val t: AudioTrack = AudioTrack.Builder()
                .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(SR).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                .setBufferSizeInBytes(data.size * 2)
                .setTransferMode(AudioTrack.MODE_STATIC)
                .build()
            t.write(data, 0, data.size)
            t.play()
            main.postDelayed({ try { t.stop() } catch (e: Exception) { }; try { t.release() } catch (e: Exception) { } }, data.size * 1000L / SR + 250)
        } catch (e: Exception) { }
    }
}

/** ตัวเลือกเสียงแจ้งเตือนแชท (วางในหน้าตั้งค่า) แตะแล้วเล่นตัวอย่างและบันทึกทันที */
@Composable
fun ChatSoundPicker() {
    val ctx = LocalContext.current
    var sel by remember { mutableStateOf(ChatSound.selected(ctx)) }
    Column(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 14.dp)) {
        Text("เสียงแจ้งเตือนข้อความแชท", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = CA_T)
        Text("แตะเพื่อฟังตัวอย่างและเลือก", fontSize = 12.sp, color = CA_S, modifier = Modifier.padding(top = 2.dp, bottom = 6.dp))
        for (o in ChatSound.options) {
            Row(
                Modifier.fillMaxWidth().height(44.dp).clickable { sel = o.id; ChatSound.select(ctx, o.id); ChatSound.play(ctx, o.id) },
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(Modifier.size(20.dp).clip(CircleShape).border(2.dp, if (sel == o.id) CA_P else CA_LINE, CircleShape), contentAlignment = Alignment.Center) {
                    if (sel == o.id) Box(Modifier.size(10.dp).clip(CircleShape).background(CA_P))
                }
                Text(o.label, fontSize = 14.sp, color = CA_T, fontWeight = if (sel == o.id) FontWeight.Bold else FontWeight.Normal, modifier = Modifier.padding(start = 12.dp))
            }
        }
    }
}

// ───────── แบนเนอร์ในแอป ─────────
/** วางบนสุดของแอป (ใน Box ที่เต็มจอ) แสดงข้อความแชทใหม่ ตอบได้เลย มีขีดเวลาไหลแล้วพับเอง */
@Composable
fun ChatBannerHost(role: String) {
    val list = ChatAlerts.items.toList()
    if (list.isEmpty()) return
    Column(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 10.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        for (it in list) key(it.orderId) { ChatBannerCard(it, role) }
    }
}

@Composable
private fun ChatBannerCard(item: ChatAlerts.Item, role: String) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val total = 9000L
    var collapsed by remember(item.seq) { mutableStateOf(false) }
    var left by remember(item.seq) { mutableLongStateOf(total) }
    var reply by remember(item.orderId) { mutableStateOf("") }
    var focused by remember { mutableStateOf(false) }
    var sending by remember { mutableStateOf(false) }

    LaunchedEffect(item.seq, collapsed, focused, reply) {
        if (!collapsed && !focused && reply.isEmpty()) {
            while (left > 0L) { delay(50); left -= 50L }
            collapsed = true
        }
    }

    fun open() { ChatAlerts.openRequest.value = item.orderId; ChatAlerts.clear(ctx, item.orderId) }
    fun send() {
        val t: String = reply.trim()
        if (t.isEmpty() || sending) return
        sending = true
        scope.launch {
            val ok: Boolean = ChatSend.send(item.orderId, role, t)
            sending = false
            if (ok) { reply = ""; ChatAlerts.clear(ctx, item.orderId) }
        }
    }

    if (collapsed) {
        Row(
            Modifier.fillMaxWidth().shadow(4.dp, RoundedCornerShape(22.dp)).clip(RoundedCornerShape(22.dp)).background(Color.White)
                .clickable { collapsed = false; left = total }.padding(start = 12.dp, end = 6.dp).height(40.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(CA_P))
            Text(item.title, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = CA_T, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(start = 8.dp))
            Text("ปิด", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = CA_S, modifier = Modifier.clickable { ChatAlerts.clear(ctx, item.orderId) }.padding(horizontal = 12.dp, vertical = 10.dp))
        }
        return
    }

    Column(Modifier.fillMaxWidth().shadow(8.dp, RoundedCornerShape(16.dp)).clip(RoundedCornerShape(16.dp)).background(Color.White)) {
        Box(Modifier.fillMaxWidth().height(3.dp).background(CA_LINE)) {
            Box(Modifier.fillMaxWidth((left.toFloat() / total.toFloat()).coerceIn(0f, 1f)).fillMaxHeight().background(CA_P))
        }
        Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 4.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(item.title, fontSize = 14.sp, fontWeight = FontWeight.ExtraBold, color = CA_T, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).clickable { open() })
            Text("ย่อ", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = CA_S, modifier = Modifier.clickable { collapsed = true }.padding(horizontal = 12.dp, vertical = 8.dp))
        }
        Text(item.text, fontSize = 14.sp, color = CA_T, maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.fillMaxWidth().clickable { open() }.padding(horizontal = 14.dp, vertical = 2.dp))
        Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 10.dp, top = 8.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f).height(40.dp).clip(RoundedCornerShape(20.dp)).background(CA_G).padding(horizontal = 14.dp), contentAlignment = Alignment.CenterStart) {
                if (reply.isEmpty()) Text("พิมพ์ตอบ...", fontSize = 14.sp, color = CA_S)
                BasicTextField(
                    value = reply, onValueChange = { reply = it }, singleLine = true,
                    textStyle = TextStyle(fontSize = 14.sp, color = CA_T),
                    modifier = Modifier.fillMaxWidth().onFocusChanged { focused = it.isFocused }
                )
            }
            Box(
                Modifier.padding(start = 8.dp).height(40.dp).clip(RoundedCornerShape(20.dp)).background(if (reply.isBlank() || sending) CA_LINE else CA_P)
                    .clickable { send() }.padding(horizontal = 16.dp),
                contentAlignment = Alignment.Center
            ) { Text(if (sending) "..." else "ส่ง", fontSize = 13.sp, fontWeight = FontWeight.ExtraBold, color = if (reply.isBlank() || sending) CA_S else Color.White) }
        }
    }
}
