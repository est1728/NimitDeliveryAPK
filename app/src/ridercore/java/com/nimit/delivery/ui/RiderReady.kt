package com.nimit.delivery.ui

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver

/** ความพร้อมรับงานของเครื่องนี้ (แจ้งเตือนทั้งแอพ / ช่องเสียง "งานใหม่" / ไม่จำกัดแบตเตอรี่) เหมือนแอปร้านค้า */
class RiderReadiness(val notif: Boolean, val channel: Boolean, val battery: Boolean) {
    val allOk: Boolean get() = notif && channel && battery
}

private const val JOB_CH = "rider_job"
private val RdGreen = Color(0xFF16A34A)
private val RdRed = Color(0xFFDC2626)

fun riderReadiness(ctx: Context): RiderReadiness {
    val notif: Boolean = NotificationManagerCompat.from(ctx).areNotificationsEnabled()
    var channel = true
    if (Build.VERSION.SDK_INT >= 26) {
        val ch = ctx.getSystemService(NotificationManager::class.java).getNotificationChannel(JOB_CH)
        if (ch != null && ch.importance == NotificationManager.IMPORTANCE_NONE) channel = false
    }
    val pm = ctx.getSystemService(Context.POWER_SERVICE) as PowerManager
    return RiderReadiness(notif, channel, pm.isIgnoringBatteryOptimizations(ctx.packageName))
}

private fun rdGo(ctx: Context, i: Intent) {
    try { ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (e: Exception) {
        try { ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + ctx.packageName)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (e2: Exception) { }
    }
}

fun riderOpenNotifSettings(ctx: Context) {
    rdGo(ctx, Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName))
}

fun riderOpenChannelSettings(ctx: Context) {
    if (Build.VERSION.SDK_INT >= 26) rdGo(ctx, Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName).putExtra(Settings.EXTRA_CHANNEL_ID, JOB_CH))
    else riderOpenNotifSettings(ctx)
}

fun riderOpenBatterySettings(ctx: Context) {
    // หน้าต่างระบบ "อนุญาตให้แอพทำงานเบื้องหลังตลอดเวลา?" ถ้าเครื่องไม่รองรับ → หน้าข้อมูลแอพ
    rdGo(ctx, Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:" + ctx.packageName)))
}

/** อ่านสถานะใหม่ทุกครั้งที่กลับเข้าแอพ (เช่น กลับจากหน้าตั้งค่า) */
@Composable
private fun rememberRiderReadiness(): RiderReadiness {
    val ctx = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val ob = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_RESUME) tick++ }
        owner.lifecycle.addObserver(ob)
        onDispose { owner.lifecycle.removeObserver(ob) }
    }
    tick.hashCode()
    return riderReadiness(ctx)
}

/** ป๊อบอัพพาไปหน้าตั้งค่าเมื่อแจ้งเตือนถูกปิด / แบตเตอรี่จำกัดอยู่ (ถามครั้งละอย่าง ปิดไว้ทีหลังได้จนกว่าจะเปิดแอพใหม่) */
@Composable
fun RiderReadyGate() {
    val ctx = LocalContext.current
    val r: RiderReadiness = rememberRiderReadiness()
    var laterNotif by remember { mutableStateOf(false) }
    var laterBattery by remember { mutableStateOf(false) }
    if ((!r.notif || !r.channel) && !laterNotif) {
        val tAll: Boolean = !r.notif
        RiderReadyDialog(
            "เปิดการแจ้งเตือนเพื่อรับงาน",
            if (tAll) "การแจ้งเตือนของแอพปิดอยู่ จะไม่ได้ยินเสียงเตือนเมื่อมีงานใหม่ กดปุ่มด้านล่างเพื่อไปหน้าตั้งค่าแล้วเปิดการแจ้งเตือน"
            else "ช่อง \"งานใหม่\" ถูกปิดไว้ จะไม่เห็นแจ้งเตือนเมื่อมีงานใหม่ กดปุ่มด้านล่างเพื่อไปเปิดช่องนี้",
            "ไปหน้าตั้งค่า", "ไว้ทีหลัง",
            { if (tAll) riderOpenNotifSettings(ctx) else riderOpenChannelSettings(ctx) },
            { laterNotif = true }
        )
    } else if (r.notif && r.channel && !r.battery && !laterBattery) {
        RiderReadyDialog(
            "ตั้งแอพให้ไม่ถูกจำกัดแบตเตอรี่",
            "เครื่องบางรุ่นปิดแอพที่อยู่เบื้องหลังเพื่อประหยัดแบตเตอรี่ ทำให้เสียงเตือนงานใหม่ไม่ดังตอนปิดจอ กดปุ่มด้านล่างแล้วเลือก \"อนุญาต\" ในหน้าต่างที่ขึ้นมา",
            "ไปหน้าตั้งค่า", "ไว้ทีหลัง",
            { riderOpenBatterySettings(ctx) },
            { laterBattery = true }
        )
    }
}

@Composable
private fun RiderReadyDialog(title: String, text: String, ok: String, later: String, onOk: () -> Unit, onLater: () -> Unit) {
    Dialog(onDismissRequest = onLater) {
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Color.White).padding(20.dp)) {
            Text(title, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold, color = C.Text, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
            Text(text, fontSize = 14.sp, color = C.Subtext, lineHeight = 21.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 16.dp))
            Box(Modifier.fillMaxWidth().height(48.dp).clip(RoundedCornerShape(12.dp)).background(C.Primary).clickable { onOk() }, contentAlignment = Alignment.Center) {
                Text(ok, fontSize = 15.sp, fontWeight = FontWeight.ExtraBold, color = Color.White)
            }
            Text(later, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = C.Subtext, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().clickable { onLater() }.padding(top = 12.dp, bottom = 4.dp))
        }
    }
}

/** การ์ดในเมนูข้าง: สรุปว่าเครื่องนี้พร้อมรับงานครบไหม กดแถวที่ขาดเพื่อไปหน้าตั้งค่า + สวิตช์เตือนซ้ำ */
@Composable
fun RiderReadyCard() {
    val ctx = LocalContext.current
    val r: RiderReadiness = rememberRiderReadiness()
    Column(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 14.dp, bottom = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("ความพร้อมรับงาน", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = C.Text, modifier = Modifier.weight(1f))
            Text(if (r.allOk) "พร้อมครบ" else "ยังไม่ครบ", fontSize = 12.sp, fontWeight = FontWeight.ExtraBold, color = if (r.allOk) RdGreen else RdRed)
        }
        Spacer(Modifier.height(6.dp))
        RdRow("การแจ้งเตือนของแอพ", r.notif) { riderOpenNotifSettings(ctx) }
        RdRow("ช่องแจ้งเตือน \"งานใหม่\"", r.channel) { riderOpenChannelSettings(ctx) }
        RdRow("ไม่จำกัดแบตเตอรี่", r.battery) { riderOpenBatterySettings(ctx) }
    }
    RiderRepeatSwitch()
}

@Composable
private fun RdRow(label: String, ok: Boolean, onFix: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(enabled = !ok) { onFix() }.padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(if (ok) "✓" else "✕", fontSize = 13.sp, fontWeight = FontWeight.ExtraBold, color = if (ok) RdGreen else RdRed, modifier = Modifier.width(20.dp))
        Text(label, fontSize = 13.sp, color = C.Text, modifier = Modifier.weight(1f))
        if (!ok) Text("ไปตั้งค่า", fontSize = 12.sp, fontWeight = FontWeight.ExtraBold, color = C.Primary)
    }
}
