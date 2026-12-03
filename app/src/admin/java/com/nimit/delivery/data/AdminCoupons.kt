package com.nimit.delivery.data

import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import kotlinx.coroutines.tasks.await

class AdminCoupon(val id: String, val d: Map<String, Any>) {
    fun s(k: String): String = d[k]?.toString() ?: ""
    fun n(k: String): Double = (d[k] as? Number)?.toDouble() ?: 0.0
    val type: String get() = s("type")
    val endAt: Long get() = (d["endAt"] as? Number)?.toLong() ?: 0L
    val createdSec: Long get() = (d["createdAt"] as? com.google.firebase.Timestamp)?.seconds ?: 0L
}

object AdminCouponsApi {
    private val db: FirebaseFirestore get() = FirebaseFirestore.getInstance()

    private fun numAny(d: Double): Any = if (d % 1.0 == 0.0) d.toLong() else d

    fun listen(onChange: (List<AdminCoupon>) -> Unit, onError: (String) -> Unit): ListenerRegistration {
        return db.collection("coupons").addSnapshotListener { snap, e ->
            if (e != null) onError(e.message ?: "โหลดคูปองไม่ได้")
            if (snap != null) onChange(snap.documents.map { AdminCoupon(it.id, it.data ?: emptyMap()) })
        }
    }

    /** เพิ่มคูปอง (โครงข้อมูลเหมือนเว็บ) */
    suspend fun add(title: String, type: String, value: Double, maxDiscount: Double, minOrder: Double, shopId: String, shopName: String, endAt: Long) {
        val m = HashMap<String, Any>()
        m["title"] = title
        m["type"] = type
        m["value"] = numAny(value)
        m["maxDiscount"] = numAny(maxDiscount)
        m["minOrderAmount"] = numAny(minOrder)
        m["shopId"] = shopId
        m["shopName"] = shopName
        m["endAt"] = endAt
        m["active"] = true
        m["createdAt"] = FieldValue.serverTimestamp()
        db.collection("coupons").add(m).await()
    }

    /** ส่งคูปองใบเดิมซ้ำ: รอบ +1 เปิดให้เก็บใหม่ได้ (คนที่เก็บ/ใช้ไปแล้วเก็บได้อีกครั้ง) พร้อมตั้งวันหมดเขตใหม่ */
    suspend fun resend(id: String, days: Double) {
        val ref = db.collection("coupons").document(id)
        val cur = ref.get().await().getLong("round") ?: 1L
        val m = HashMap<String, Any>()
        m["round"] = cur + 1
        m["active"] = true
        m["endAt"] = System.currentTimeMillis() + (days * 86400000.0).toLong()
        m["resentAt"] = FieldValue.serverTimestamp()
        ref.update(m).await()
    }

    suspend fun delete(id: String) {
        db.collection("coupons").document(id).delete().await()
    }
}
