package com.nimit.delivery.ui

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.SetOptions
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import com.nimit.delivery.data.Session
import kotlinx.coroutines.delay

/*
 * แจ้งเตือนสถานะออเดอร์/ข้อความแชทสำหรับแอปลูกค้า
 *  - เปิดแอปอยู่: แบนเนอร์เลื่อนลงจากด้านบน (แตะแล้วไปหน้าติดตามออเดอร์ หรือหน้าแชท)
 *  - ปิดแอป/อยู่เบื้องหลัง: แจ้งเตือนของระบบ ช่อง "orders" (ความสำคัญสูง = เด้งเป็นแบนเนอร์บนจอ)
 * ใช้ข้อความ FCM แบบ data-only ที่เซิร์ฟเวอร์ส่งอยู่แล้ว (title, body, orderId, orderDocId, url)
 */
object CustomerPush {
    private const val TAG = "CustomerPush"
    const val CHANNEL = "orders"
    private val main = Handler(Looper.getMainLooper())
    private var seq = 0L

    class Banner(val title: String, val body: String, val orderDocId: String, val chat: Boolean, val seq: Long)

    /** แบนเนอร์ที่กำลังแสดง (อันล่าสุดแทนอันเดิม) */
    val banner = mutableStateOf<Banner?>(null)

    /** คำขอเปิดหน้า: (id เอกสารออเดอร์, เปิดแชทไหม) ตั้งจากแบนเนอร์/แตะแจ้งเตือน แล้ว NimitNav เป็นคนนำทาง */
    val openRequest = mutableStateOf<Pair<String, Boolean>?>(null)

    /** ตัดอีโมจิ/สัญลักษณ์ออกจากข้อความที่เซิร์ฟเวอร์ส่งมา (ไม่ใช้อีโมจิใน UI) */
    fun clean(s: String): String = s.replace(Regex("[\\p{So}\\uFE0F\\u200D]"), "").trim()

    fun showBanner(title: String, body: String, orderDocId: String, chat: Boolean) {
        seq += 1
        val b = Banner(title, body, orderDocId, chat, seq)
        main.post { banner.value = b }
    }

    fun handleIntent(intent: Intent?) {
        if (intent == null) return
        val id: String = intent.getStringExtra("pushOrderDocId") ?: return
        val chat: Boolean = intent.getBooleanExtra("pushChat", false)
        intent.removeExtra("pushOrderDocId")
        if (id.isNotEmpty()) openRequest.value = id to chat
    }

    fun ensureChannel(ctx: Context) {
        if (Build.VERSION.SDK_INT < 26) return
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "สถานะออเดอร์", NotificationManager.IMPORTANCE_HIGH))
    }

    fun showSystem(ctx: Context, title: String, body: String, orderDocId: String, chat: Boolean) {
        ensureChannel(ctx)
        val nid: Int = ("ord_" + (orderDocId.ifEmpty { title })).hashCode()
        val open: Intent = (ctx.packageManager.getLaunchIntentForPackage(ctx.packageName) ?: Intent())
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            .putExtra("pushOrderDocId", orderDocId).putExtra("pushChat", chat)
        val pi: PendingIntent = PendingIntent.getActivity(ctx, nid, open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val n = NotificationCompat.Builder(ctx, CHANNEL)
            .setSmallIcon(com.nimit.delivery.R.drawable.ic_stat_nimit).setColor(0xFF0C4AA6.toInt())
            .setContentTitle(title).setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(if (chat) NotificationCompat.CATEGORY_MESSAGE else NotificationCompat.CATEGORY_STATUS)
            .setDefaults(NotificationCompat.DEFAULT_ALL)
            .setAutoCancel(true).setContentIntent(pi).build()
        try { NotificationManagerCompat.from(ctx).notify(nid, n) } catch (e: SecurityException) { Log.w(TAG, "no notification permission") }
    }
}

/** เอกสาร fcmTokens/{เบอร์โทร}_customer (เหมือนที่เว็บ fcm.js ใช้) — เก็บโทเคนเครื่องนี้ไว้ใน token และ tokens */
object CustomerFcm {
    private const val TAG = "CustomerFcm"
    private fun ref(phone: String) = FirebaseFirestore.getInstance().collection("fcmTokens").document(phone + "_customer")
    private fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences("nimit_customer_push", Context.MODE_PRIVATE)

    fun save(ctx: Context, phone: String, token: String) {
        if (phone.isEmpty() || token.isEmpty()) return
        val p = prefs(ctx)
        val oldPhone: String = p.getString("phone", "") ?: ""
        val oldToken: String = p.getString("token", "") ?: ""
        val m = HashMap<String, Any?>()
        m["token"] = token
        m["tokens"] = FieldValue.arrayUnion(token)
        m["role"] = "customer"
        m["uid"] = phone
        m["platform"] = "android"
        m["updatedAt"] = FieldValue.serverTimestamp()
        ref(phone).set(m, SetOptions.merge())
            .addOnSuccessListener {
                p.edit().putString("phone", phone).putString("token", token).apply()
                // เปลี่ยนบัญชีบนเครื่องเดิม: เอาโทเคนออกจากบัญชีเก่า / โทเคนเก่าของบัญชีนี้ออก
                if (oldPhone.isNotEmpty() && oldPhone != phone && oldToken.isNotEmpty()) detach(oldPhone, oldToken)
                else if (oldToken.isNotEmpty() && oldToken != token) ref(phone).update("tokens", FieldValue.arrayRemove(oldToken))
            }
            .addOnFailureListener { e -> Log.w(TAG, "save token failed: " + e.message) }
    }

    fun register(ctx: Context) {
        val phone: String = Session(ctx).customerPhone.orEmpty()
        if (phone.isEmpty()) return
        try {
            FirebaseMessaging.getInstance().token
                .addOnSuccessListener { t: String? -> if (t != null) save(ctx, phone, t) }
                .addOnFailureListener { e -> Log.w(TAG, "get token failed: " + e.message) }
        } catch (e: Exception) { Log.w(TAG, "register failed: " + e.message) }
    }

    /** ออกจากระบบ: เอาโทเคนของเครื่องนี้ออกจากบัญชีนี้ */
    fun unregister(ctx: Context, phone: String) {
        val p = prefs(ctx)
        val mine: String = p.getString("token", "") ?: ""
        if (phone.isEmpty() || mine.isEmpty()) return
        detach(phone, mine)
        p.edit().remove("phone").remove("token").apply()
    }

    private fun detach(phone: String, token: String) {
        try {
            val r = ref(phone)
            r.update("tokens", FieldValue.arrayRemove(token)).addOnCompleteListener {
                r.get().addOnSuccessListener { d ->
                    if (d.exists() && d.getString("token") == token) {
                        val rest: List<*> = (d.get("tokens") as? List<*>) ?: emptyList<Any>()
                        val next: String = rest.firstOrNull { it is String && it.isNotEmpty() } as? String ?: ""
                        if (next.isNotEmpty()) r.update("token", next) else r.update("token", FieldValue.delete())
                    }
                }
            }
        } catch (e: Exception) { Log.w(TAG, "detach failed: " + e.message) }
    }
}

class CustomerMessagingService : FirebaseMessagingService() {
    override fun onNewToken(token: String) {
        val phone: String = Session(this).customerPhone.orEmpty()
        if (phone.isNotEmpty()) CustomerFcm.save(this, phone, token)
    }

    override fun onMessageReceived(message: RemoteMessage) {
        val ctx: Context = applicationContext
        if (Session(ctx).customerPhone.isNullOrEmpty()) return
        // สวิตช์ "การแจ้งเตือน" ในเมนู (ค่าเริ่มต้น = เปิด)
        if (!ctx.getSharedPreferences("nimit", Context.MODE_PRIVATE).getBoolean("notifEnabled", true)) return
        val d: Map<String, String> = message.data
        val title: String = CustomerPush.clean(d["title"] ?: message.notification?.title.orEmpty())
        val body: String = CustomerPush.clean(d["body"] ?: message.notification?.body.orEmpty())
        if (title.isEmpty() && body.isEmpty()) return
        val docId: String = d["orderDocId"].orEmpty()
        val chat: Boolean = (d["url"] ?: "").startsWith("/chat.html")
        if (chat && docId.isNotEmpty() && ChatAlerts.viewingChat == docId) return   // เปิดหน้าแชทนี้อยู่แล้ว
        if (ChatAlerts.appVisible()) {
            CustomerPush.showBanner(title, body, docId, chat)
            Handler(Looper.getMainLooper()).post { ChatSound.play(ctx) }
        } else CustomerPush.showSystem(ctx, title, body, docId, chat)
    }
}

private const val CP_BELL = "M12 22c1.1 0 2-.9 2-2h-4c0 1.1.89 2 2 2zm6-6v-5c0-3.07-1.64-5.64-4.5-6.32V4c0-.83-.67-1.5-1.5-1.5s-1.5.67-1.5 1.5v.68C7.63 5.36 6 7.92 6 11v5l-2 2v1h16v-1l-2-2z"
private const val CP_CLOSE = "M19 6.41L17.59 5 12 10.59 6.41 5 5 6.41 10.59 12 5 17.59 6.41 19 12 13.41 17.59 19 19 17.59 13.41 12z"

/** แบนเนอร์เลื่อนลงจากด้านบน วางทับทุกหน้า ปิดเองใน 6 วินาที */
@Composable
fun CustomerBannerHost() {
    val b: CustomerPush.Banner? = CustomerPush.banner.value
    LaunchedEffect(b?.seq) {
        if (b != null) { delay(6000); if (CustomerPush.banner.value?.seq == b.seq) CustomerPush.banner.value = null }
    }
    // จำแบนเนอร์ล่าสุดไว้ให้อนิเมชันเลื่อนออกยังมีเนื้อหาอยู่ตอน b กลายเป็น null
    var last by remember { mutableStateOf<CustomerPush.Banner?>(null) }
    if (b != null && last?.seq != b.seq) last = b
    Box(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 10.dp, vertical = 6.dp)) {
        AnimatedVisibility(
            visible = b != null,
            enter = slideInVertically { -it } ,
            exit = slideOutVertically { -it } + fadeOut()
        ) {
            val cur: CustomerPush.Banner = last ?: return@AnimatedVisibility
            Row(
                Modifier.fillMaxWidth().shadow(8.dp, RoundedCornerShape(16.dp)).clip(RoundedCornerShape(16.dp)).background(Color.White)
                    .clickable {
                        CustomerPush.banner.value = null
                        if (cur.orderDocId.isNotEmpty()) CustomerPush.openRequest.value = cur.orderDocId to cur.chat
                    }.padding(horizontal = 12.dp, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(Modifier.size(34.dp).clip(CircleShape).background(Color(0xFF0C4AA6)), contentAlignment = Alignment.Center) { PathIcon(CP_BELL, Color.White, 18.dp) }
                Column(Modifier.weight(1f)) {
                    Text(cur.title, fontSize = 14.sp, fontWeight = FontWeight.ExtraBold, color = Color(0xFF0F172A), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (cur.body.isNotEmpty()) Text(cur.body, fontSize = 12.5.sp, color = Color(0xFF64748B), maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                Box(Modifier.size(28.dp).clip(CircleShape).clickable { CustomerPush.banner.value = null }, contentAlignment = Alignment.Center) { PathIcon(CP_CLOSE, Color(0xFF94A3B8), 14.dp) }
            }
        }
    }
}
