package com.nimit.delivery.ui

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.TextButton
import androidx.compose.material3.Text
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.SetOptions
import com.nimit.delivery.data.listenRetry

/**
 * เปิด-ปิดแอพเฉพาะเขตของแอดมินนี้ (franchiseZones/{เขต}.appClosed + closeReason)
 * ลูกค้าในเขตเห็นป้ายปิดพร้อมเหตุผล ลูกค้าเขตอื่นใช้ปกติ (ปิดทั้งระบบอยู่ที่หน้า Developer)
 */
@Composable
fun AdminZoneCloseCard(zoneId: String) {
    val ctx = LocalContext.current
    var closed by remember { mutableStateOf(false) }
    var curReason by remember { mutableStateOf("") }
    var reason by remember { mutableStateOf("") }
    val db: FirebaseFirestore = FirebaseFirestore.getInstance()

    DisposableEffect(zoneId) {
        val reg: ListenerRegistration = db.collection("franchiseZones").document(zoneId).listenRetry { s: DocumentSnapshot ->
            closed = s.getBoolean("appClosed") == true
            curReason = s.getString("closeReason") ?: ""
        }
        onDispose { reg.remove() }
    }

    var askClose by remember { mutableStateOf(false) }

    val save = { close: Boolean, r: String ->
        val m: Map<String, Any> = mapOf("franchiseId" to zoneId, "appClosed" to close, "closeReason" to (if (close) r else ""), "closedAt" to FieldValue.serverTimestamp())
        db.collection("franchiseZones").document(zoneId).set(m, SetOptions.merge())
            .addOnSuccessListener {
                Toast.makeText(ctx, if (close) "ปิดแอพเขตนี้แล้ว" else "เปิดแอพเขตนี้แล้ว", Toast.LENGTH_SHORT).show()
                db.collection("appStatusLogs").add(mapOf("action" to (if (close) "close" else "open"), "reason" to r, "zone" to zoneId, "at" to FieldValue.serverTimestamp(), "by" to "AdminApp"))
            }
            .addOnFailureListener { e: Exception -> Toast.makeText(ctx, "ไม่สำเร็จ: " + (e.message ?: ""), Toast.LENGTH_SHORT).show() }
    }

    Row(
        Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 12.dp).clip(RoundedCornerShape(18.dp)).background(Color.White).padding(16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text("เปิด-ปิดแอพเขตนี้", fontSize = 15.sp, fontWeight = FontWeight.ExtraBold, color = C.Text)
            Text(
                if (closed) "ปิดอยู่" + (if (curReason.isNotEmpty()) " — " + curReason else "") else "เปิดใช้งานอยู่",
                fontSize = 12.5.sp, fontWeight = FontWeight.Bold, color = if (closed) Color(0xFFDC2626) else Color(0xFF16A34A),
                modifier = Modifier.padding(top = 2.dp)
            )
        }
        Switch(
            checked = !closed,
            onCheckedChange = { on: Boolean -> if (on) save(false, "") else { reason = ""; askClose = true } }
        )
    }

    if (askClose) {
        AlertDialog(
            onDismissRequest = { askClose = false },
            title = { Text("ปิดแอพเขตนี้") },
            text = {
                Column {
                    Text("ลูกค้าในเขตจะเห็นเหตุผลนี้บนป้าย", fontSize = 12.sp, color = C.Subtext)
                    OutlinedTextField(value = reason, onValueChange = { reason = it }, placeholder = { Text("เหตุผล (บังคับ)") }, modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val r: String = reason.trim()
                    if (r.isEmpty()) { Toast.makeText(ctx, "กรุณาใส่เหตุผล", Toast.LENGTH_SHORT).show(); return@TextButton }
                    askClose = false
                    save(true, r)
                }) { Text("ปิดแอพ", color = Color(0xFFDC2626)) }
            },
            dismissButton = { TextButton(onClick = { askClose = false }) { Text("ยกเลิก") } }
        )
    }
}
