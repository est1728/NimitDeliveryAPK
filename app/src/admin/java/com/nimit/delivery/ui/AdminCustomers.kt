package com.nimit.delivery.ui

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.SetOptions
import com.nimit.delivery.data.listenRetry

private val CRed = Color(0xFFDC2626)
private val CRedL = Color(0xFFFEE2E2)
private val CBorder = Color(0xFFEEF1F6)

private class AdminCustomer(val id: String, val d: Map<String, Any>) {
    fun s(k: String): String = d[k]?.toString() ?: ""
    val name: String get() = s("name")
    val banned: Boolean get() = d["banned"] == true
}

private fun cToast(ctx: Context, msg: String) {
    Toast.makeText(ctx, msg, Toast.LENGTH_SHORT).show()
}

/**
 * ลูกค้าในเขตของแอดมินนี้ (franchiseId ตรงกับเขตที่ล็อกอิน) พร้อมค้นหาและระงับ/ปลดระงับ
 * zoneId ว่าง (แอดมินส่วนกลาง) = เห็นทุกเขต
 */
@Composable
fun AdminCustomersPage(zoneId: String) {
    val ctx = LocalContext.current
    var all by remember { mutableStateOf<List<AdminCustomer>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var q by remember { mutableStateOf("") }
    var onlyBanned by remember { mutableStateOf(false) }
    var banFor by remember { mutableStateOf<AdminCustomer?>(null) }
    var reason by remember { mutableStateOf("") }
    var unbanFor by remember { mutableStateOf<AdminCustomer?>(null) }

    DisposableEffect(zoneId) {
        val col = FirebaseFirestore.getInstance().collection("customers")
        val query: Query = if (zoneId.isNotEmpty()) col.whereEqualTo("franchiseId", zoneId) else col
        val reg: ListenerRegistration = query.listenRetry({ e: Exception -> error = e.message }) { snap ->
            all = snap.documents.map { x -> AdminCustomer(x.id, x.data ?: emptyMap()) }
            error = null
        }
        onDispose { reg.remove() }
    }

    val key: String = q.trim().lowercase()
    val shown: List<AdminCustomer> = (all ?: emptyList())
        .filter { c: AdminCustomer -> (!onlyBanned || c.banned) && (key.isEmpty() || c.name.lowercase().contains(key) || c.id.contains(key)) }
        .sortedBy { it.name }
        .take(300)

    Column(Modifier.fillMaxSize().background(C.Gray)) {
        Text("ลูกค้า", fontSize = 20.sp, fontWeight = FontWeight.ExtraBold, color = C.Text, modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 14.dp, bottom = 6.dp))
        OutlinedTextField(
            value = q, onValueChange = { q = it }, singleLine = true,
            placeholder = { Text("ค้นหาชื่อหรือเบอร์") },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp)
        )
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (all == null) "กำลังโหลด..." else "พบ " + shown.size + " คน",
                fontSize = 12.sp, color = C.Subtext, modifier = Modifier.weight(1f)
            )
            Text(
                if (onlyBanned) "แสดงทั้งหมด" else "เฉพาะที่โดนระงับ",
                fontSize = 12.5.sp, fontWeight = FontWeight.Bold, color = C.Primary,
                modifier = Modifier.clip(RoundedCornerShape(10.dp)).clickable { onlyBanned = !onlyBanned }.padding(horizontal = 8.dp, vertical = 4.dp)
            )
        }
        val err: String? = error
        if (err != null) Text("โหลดไม่สำเร็จ: " + err, fontSize = 12.sp, color = CRed, modifier = Modifier.padding(horizontal = 16.dp))
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(shown, key = { it.id }) { c: AdminCustomer ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Color.White)
                        .border(BorderStroke(1.5.dp, CBorder), RoundedCornerShape(16.dp)).padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(c.name.ifEmpty { "ไม่มีชื่อ" }, fontSize = 14.5.sp, fontWeight = FontWeight.ExtraBold, color = C.Text, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                            if (c.banned) {
                                Spacer(Modifier.width(6.dp))
                                Text("ระงับ", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = CRed, modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(CRedL).padding(horizontal = 6.dp, vertical = 1.dp))
                            }
                        }
                        Text(c.id, fontSize = 12.sp, color = C.Subtext)
                        if (c.banned && c.s("banReason").isNotEmpty()) Text("เหตุผล: " + c.s("banReason"), fontSize = 11.5.sp, color = CRed, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    Text(
                        if (c.banned) "ปลดระงับ" else "ระงับ",
                        fontSize = 12.5.sp, fontWeight = FontWeight.Bold, color = if (c.banned) C.Primary else CRed,
                        modifier = Modifier.clip(RoundedCornerShape(12.dp)).background(if (c.banned) Color(0xFFE7EFFC) else CRedL)
                            .clickable { if (c.banned) unbanFor = c else { reason = ""; banFor = c } }.padding(horizontal = 14.dp, vertical = 9.dp)
                    )
                }
            }
            if (all != null && shown.isEmpty()) item {
                Box(Modifier.fillMaxWidth().padding(top = 40.dp), contentAlignment = Alignment.Center) {
                    Text(if (zoneId.isNotEmpty() && (all ?: emptyList()).isEmpty()) "ยังไม่มีลูกค้าที่ติดเขตนี้" else "ไม่พบลูกค้า", fontSize = 13.sp, color = C.Subtext)
                }
            }
            item { Spacer(Modifier.height(20.dp)) }
        }
    }

    val bf: AdminCustomer? = banFor
    if (bf != null) {
        AlertDialog(
            onDismissRequest = { banFor = null },
            title = { Text("ระงับ " + bf.name.ifEmpty { bf.id }) },
            text = {
                Column {
                    Text("ลูกค้าจะเห็นข้อความนี้ และใช้งานไม่ได้จนกว่าจะปลดระงับ", fontSize = 12.sp, color = C.Subtext)
                    OutlinedTextField(value = reason, onValueChange = { reason = it }, placeholder = { Text("เหตุผล (บังคับ)") }, modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val r: String = reason.trim()
                    if (r.isEmpty()) { cToast(ctx, "กรุณาใส่เหตุผล"); return@TextButton }
                    setBan(ctx, bf.id, true, r)
                    banFor = null
                }) { Text("ระงับ", color = CRed) }
            },
            dismissButton = { TextButton(onClick = { banFor = null }) { Text("ยกเลิก") } }
        )
    }
    val uf: AdminCustomer? = unbanFor
    if (uf != null) {
        AlertDialog(
            onDismissRequest = { unbanFor = null },
            title = { Text("ปลดระงับ " + uf.name.ifEmpty { uf.id } + " ?") },
            confirmButton = { TextButton(onClick = { setBan(ctx, uf.id, false, ""); unbanFor = null }) { Text("ปลดระงับ") } },
            dismissButton = { TextButton(onClick = { unbanFor = null }) { Text("ยกเลิก") } }
        )
    }
}

private fun setBan(ctx: Context, phone: String, ban: Boolean, reason: String) {
    val db: FirebaseFirestore = FirebaseFirestore.getInstance()
    val m: Map<String, Any> = if (ban) mapOf("banned" to true, "banReason" to reason, "bannedAt" to FieldValue.serverTimestamp())
    else mapOf("banned" to false, "banReason" to "", "unbannedAt" to FieldValue.serverTimestamp())
    db.collection("customers").document(phone).set(m, SetOptions.merge())
        .addOnSuccessListener {
            cToast(ctx, if (ban) "ระงับแล้ว" else "ปลดระงับแล้ว")
            db.collection("customerBanLogs").add(mapOf("phone" to phone, "action" to (if (ban) "ban" else "unban"), "reason" to reason, "at" to FieldValue.serverTimestamp(), "by" to "Admin"))
        }
        .addOnFailureListener { e: Exception -> cToast(ctx, "ไม่สำเร็จ: " + (e.message ?: "")) }
}
