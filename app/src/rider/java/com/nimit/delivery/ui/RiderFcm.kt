package com.nimit.delivery.ui

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.SetOptions
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage

/**
 * โทเคน FCM ของแอปไรเดอร์: เอกสาร fcmTokens/{riderId}_rider  (role = rider, platform = android)
 *  - tokens: โทเคนทุกเครื่องที่ไรเดอร์คนนี้ล็อกอินอยู่   - token: โทเคนล่าสุด (แชทและเซิร์ฟเวอร์รุ่นเก่าอ่านฟิลด์นี้)
 */
object RiderFcm {
    private const val TAG = "RiderFcm"
    private fun ref(id: String) = FirebaseFirestore.getInstance().collection("fcmTokens").document(id + "_rider")
    private fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences("nimit_rider_push", Context.MODE_PRIVATE)

    fun riderIdOf(ctx: Context): String =
        ctx.applicationContext.getSharedPreferences("nimit_rider", Context.MODE_PRIVATE).getString("riderId", "") ?: ""

    fun save(ctx: Context, riderId: String, token: String) {
        if (riderId.isEmpty() || token.isEmpty()) return
        val p = prefs(ctx)
        val old: String = p.getString("fcmToken", "") ?: ""
        val m = HashMap<String, Any?>()
        m["token"] = token
        m["tokens"] = FieldValue.arrayUnion(token)
        m["role"] = "rider"
        m["platform"] = "android"
        m["riderId"] = riderId
        m["updatedAt"] = FieldValue.serverTimestamp()
        ref(riderId).set(m, SetOptions.merge())
            .addOnSuccessListener {
                p.edit().putString("fcmToken", token).apply()
                if (old.isNotEmpty() && old != token) ref(riderId).update("tokens", FieldValue.arrayRemove(old))
            }
            .addOnFailureListener { e -> Log.w(TAG, "save token failed: " + e.message) }
    }

    fun register(ctx: Context, riderId: String) {
        if (riderId.isEmpty()) return
        try {
            FirebaseMessaging.getInstance().token
                .addOnSuccessListener { t: String? -> if (t != null) save(ctx, riderId, t) }
                .addOnFailureListener { e -> Log.w(TAG, "get token failed: " + e.message) }
        } catch (e: Exception) { Log.w(TAG, "register failed: " + e.message) }
    }

    /** ออกจากระบบ: เอาโทเคนของเครื่องนี้ออก (เครื่องอื่นของไรเดอร์คนนี้ยังรับต่อได้) */
    fun unregister(ctx: Context, riderId: String) {
        if (riderId.isEmpty()) return
        val p = prefs(ctx)
        try {
            FirebaseMessaging.getInstance().token.addOnSuccessListener { cur: String? ->
                val mine: String = cur ?: (p.getString("fcmToken", "") ?: "")
                if (mine.isEmpty()) return@addOnSuccessListener
                val r = ref(riderId)
                r.update("tokens", FieldValue.arrayRemove(mine)).addOnCompleteListener {
                    r.get().addOnSuccessListener { d ->
                        if (d.exists() && d.getString("token") == mine) {
                            val rest: List<*> = (d.get("tokens") as? List<*>) ?: emptyList<Any>()
                            val next: String = rest.firstOrNull { it is String && it.isNotEmpty() } as? String ?: ""
                            if (next.isNotEmpty()) r.update("token", next) else r.update("token", FieldValue.delete())
                        }
                    }
                }
                p.edit().remove("fcmToken").apply()
            }
        } catch (e: Exception) { Log.w(TAG, "unregister failed: " + e.message) }
    }
}

/**
 * รับ push (data-only) ตอนแอปไรเดอร์ถูกปิด/อยู่เบื้องหลัง
 *  - type = new_order  → งานใหม่: แจ้งเตือนความสำคัญสูง เสียงดังรอบเดียวหรือวนซ้ำตามสวิตช์ "เตือนซ้ำ" ในหน้าบัญชี
 *  - อื่นๆ (แชท/สถานะ)  → แจ้งเตือนทั่วไป ถ้าเป็นแชทจะเปิดหน้าแชทของออเดอร์นั้นตอนแตะ
 * ถ้าแอปเปิดอยู่หน้าจอ ไม่แสดงซ้ำ (แอปเตือนเองอยู่แล้ว)
 */
class RiderMessagingService : FirebaseMessagingService() {
    override fun onNewToken(token: String) {
        RiderFcm.save(this, RiderFcm.riderIdOf(this), token)
    }

    override fun onMessageReceived(message: RemoteMessage) {
        if (RiderFcm.riderIdOf(this).isEmpty()) return          // ออกจากระบบแล้ว
        if (ChatAlerts.appVisible()) return
        if (!getSharedPreferences("rider_prefs", Context.MODE_PRIVATE).getBoolean("notif_on", true)) return
        val d: Map<String, String> = message.data
        val title: String = d["title"] ?: return
        val body: String = d["body"] ?: ""
        val type: String = d["type"] ?: ""
        val oid: String = d["orderId"] ?: ""
        if (type == "new_order") { jobAlert(this, oid, title, body); return }
        val chatId: String = Regex("[?&]orderId=([^&]+)").find(d["url"] ?: "")?.groupValues?.get(1) ?: ""
        if (title.startsWith("💬") && chatId.isNotEmpty()) chatAlert(this, chatId, title, body) else plain(this, oid, title, body)
    }

    companion object {
        private const val CH_JOB = "rider_job"
        private const val CH_PLAIN = "rider_plain"

        private fun ensureChannels(ctx: Context) {
            if (Build.VERSION.SDK_INT < 26) return
            val nm = ctx.getSystemService(NotificationManager::class.java)
            val job = NotificationChannel(CH_JOB, "งานใหม่", NotificationManager.IMPORTANCE_HIGH)
            job.setSound(
                RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM) ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION),
                AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION_EVENT).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
            )
            job.enableVibration(true)
            job.vibrationPattern = longArrayOf(0, 600, 300, 600, 300, 600)
            nm.createNotificationChannel(job)
            val pl = NotificationChannel(CH_PLAIN, "แจ้งเตือนทั่วไป", NotificationManager.IMPORTANCE_HIGH)
            pl.enableVibration(true)
            nm.createNotificationChannel(pl)
        }

        private fun open(ctx: Context, code: Int, chatId: String = ""): PendingIntent {
            val i: Intent = (ctx.packageManager.getLaunchIntentForPackage(ctx.packageName) ?: Intent())
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            if (chatId.isNotEmpty()) i.putExtra("chatOrderId", chatId)
            return PendingIntent.getActivity(ctx, code, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        }

        private fun post(ctx: Context, id: Int, n: android.app.Notification) {
            try { NotificationManagerCompat.from(ctx).notify(id, n) } catch (e: SecurityException) { }
        }

        private fun jobAlert(ctx: Context, oid: String, title: String, body: String) {
            ensureChannels(ctx)
            val id: Int = ("job_" + oid).hashCode()
            val b = NotificationCompat.Builder(ctx, CH_JOB)
                .setSmallIcon(android.R.drawable.ic_dialog_info).setColor(0xFF0C4AA6.toInt())
                .setContentTitle(title).setContentText(body)
                .setStyle(NotificationCompat.BigTextStyle().bigText(body))
                .setPriority(NotificationCompat.PRIORITY_MAX).setCategory(NotificationCompat.CATEGORY_ALARM)
                .setVibrate(longArrayOf(0, 600, 300, 600, 300, 600))
                .setSound(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM) ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION))
                .setAutoCancel(true)
                .setContentIntent(open(ctx, id))
            val n: android.app.Notification = b.build()
            // ตั้งค่า "เตือนซ้ำ" ในหน้าบัญชี: เปิด = เสียงวนจนกดดู/ปัดทิ้ง, ปิด (ค่าเริ่มต้น) = ดังรอบเดียว
            if (ctx.getSharedPreferences("rider_prefs", Context.MODE_PRIVATE).getBoolean("job_repeat", false)) n.flags = n.flags or android.app.Notification.FLAG_INSISTENT
            post(ctx, id, n)
        }

        private fun chatAlert(ctx: Context, chatId: String, title: String, body: String) {
            ChatAlerts.ensureChannel(ctx)
            val nid: Int = ChatAlerts.notifId(chatId)         // id เดียวกับตัวฟังแชทในแอป → ไม่เด้งซ้ำ 2 อัน
            val n = NotificationCompat.Builder(ctx, "chat_alert")
                .setSmallIcon(android.R.drawable.ic_dialog_info).setColor(0xFF0C4AA6.toInt())
                .setContentTitle(title).setContentText(body)
                .setStyle(NotificationCompat.BigTextStyle().bigText(body))
                .setPriority(NotificationCompat.PRIORITY_HIGH).setCategory(NotificationCompat.CATEGORY_MESSAGE)
                .setVibrate(longArrayOf(0, 300, 150, 300)).setOnlyAlertOnce(true).setAutoCancel(true)
                .setContentIntent(open(ctx, nid, chatId)).build()
            try { ChatSound.play(ctx) } catch (e: Exception) { }
            post(ctx, nid, n)
        }

        private fun plain(ctx: Context, oid: String, title: String, body: String) {
            ensureChannels(ctx)
            val id: Int = ("plain_" + oid + title).hashCode()
            val n = NotificationCompat.Builder(ctx, CH_PLAIN)
                .setSmallIcon(android.R.drawable.ic_dialog_info).setColor(0xFF0C4AA6.toInt())
                .setContentTitle(title).setContentText(body)
                .setStyle(NotificationCompat.BigTextStyle().bigText(body))
                .setPriority(NotificationCompat.PRIORITY_HIGH).setCategory(NotificationCompat.CATEGORY_MESSAGE)
                .setAutoCancel(true).setContentIntent(open(ctx, id)).build()
            post(ctx, id, n)
        }
    }
}
