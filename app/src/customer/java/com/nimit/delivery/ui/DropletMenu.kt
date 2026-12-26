package com.nimit.delivery.ui

import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import com.google.firebase.firestore.firestore
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sign
import kotlin.math.sin

/** เมนูข้างแบบหยดน้ำ: หยดที่ขอบจอยืดออกแล้วกลายเป็นกล่องเมนูมินิมอล (พอร์ตจากหน้าเว็บ shops.html) */
class DropItem(
    val label: String = "", val icon: String = "", val badge: Int = 0, val current: Boolean = false,
    val content: (@Composable () -> Unit)? = null, val onClick: () -> Unit = {}
)

object DropIc {
    const val HOME = "M3 11l9-8 9 8M6 9v11h12V9"
    const val ORDERS = "M12 7v5l3 2M3 12a9 9 0 1 0 18 0 9 9 0 0 0-18 0"
    const val CART = "M3 4h3l2 11h10l2-8H7M9 20h.01M17 20h.01"
    const val COUPON = "M3 8a2 2 0 0 0 0 8v2h18v-2a2 2 0 0 1 0-8V6H3zM14 6v12"
    const val SOCIAL = "M3 5h18v12H8l-5 4z"
    const val PIN = "M12 21s7-6 7-11a7 7 0 0 0-14 0c0 5 7 11 7 11zM12 12a2 2 0 1 0 0-4 2 2 0 0 0 0 4"
    const val BELL = "M6 17V11a6 6 0 0 1 12 0v6l2 2H4zM10 21h4"
    const val GEAR = "M4 7h16M4 17h16M9 4v6M15 14v6"
    const val OUT = "M9 4H5v16h4M16 8l4 4-4 4M20 12H9"
    const val USER = "M12 12a4 4 0 1 0 0-8 4 4 0 0 0 0 8zM4 21a8 8 0 0 1 16 0"
}

val DropInk = Color(0xFF0A2E66)
private val DropFill = Color(0xFFEAF2FF)
private val DropSub = Color(0xFF4A6A9E)


private fun dSeg(t: Float, a: Float, b: Float): Float { val x = ((t - a) / (b - a)).coerceIn(0f, 1f); return x * x * (3f - 2f * x) }
private fun dLin(t: Float, a: Float, b: Float): Float = ((t - a) / (b - a)).coerceIn(0f, 1f)
private fun dJelly(x: Float): Float = if (x >= 1f) 1f else 1f - exp(-7f * x) * cos(9f * x)
private fun dLerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t

private fun blobPath(cx: Float, cy: Float, a: Float, b: Float, n: Float, wave: Float, time: Float, u: Float): Path {
    val p = Path()
    for (i in 0 until 72) {
        val q: Float = (i / 72f * 2f * PI).toFloat()
        val c: Float = cos(q)
        val s: Float = sin(q)
        val w: Float = wave * (sin(q * 3f + time * 5f) + 0.5f * sin(q * 2f - time * 7f))
        val x: Float = cx + a * sign(c) * abs(c).pow(2f / n) + c * w
        val y: Float = cy + b * sign(s) * abs(s).pow(2f / n) + s * w
        if (i == 0) p.moveTo(x * u, y * u) else p.lineTo(x * u, y * u)
    }
    p.close()
    return p
}

@Composable
fun DropletMenu(open: Boolean, who: String, items: List<DropItem>, onClose: () -> Unit) {
    // ขนาดเมนู ตั้งได้จากหน้าผู้พัฒนา (settings/sideMenu: w, h, scale%)
    var cfgW by remember { mutableFloatStateOf(190f) }
    var cfgH by remember { mutableFloatStateOf(300f) }
    var cfgS by remember { mutableFloatStateOf(1f) }
    LaunchedEffect(Unit) {
        try {
            val d = com.google.firebase.Firebase.firestore.collection("settings").document("sideMenu").get().await()
            d.getDouble("w")?.let { cfgW = it.toFloat().coerceIn(150f, 260f) }
            d.getDouble("h")?.let { cfgH = it.toFloat().coerceIn(220f, 440f) }
            d.getDouble("scale")?.let { cfgS = (it.toFloat() / 100f).coerceIn(0.8f, 1.4f) }
        } catch (_: Exception) { }
    }
    val t = remember { Animatable(0f) }
    LaunchedEffect(open) { t.animateTo(if (open) 1f else 0f, tween(if (open) 900 else 600, easing = LinearEasing)) }
    if (!open && t.value <= 0f) return
    var time by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(Unit) { while (true) { androidx.compose.runtime.withFrameNanos { time = it / 1_000_000_000f } } }
    BackHandler(enabled = open) { onClose() }
    val tv: Float = t.value
    val scope = rememberCoroutineScope()
    val dens: Float = androidx.compose.ui.platform.LocalDensity.current.density
    val ls = rememberScrollState()
    val aF: Float = cfgW / 2f
    val bF: Float = cfgH / 2f
    val dW: Float = 2f * aF + 84f
    val dH: Float = cfgH + 120f
    val cy: Float = dH / 2f
    val cxf: Float = dW - 6f - aF
    val yu: Float = cy - bF - 28f
    val yd: Float = cy + bF + 28f

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val fit: Float = min(cfgS, maxHeight.value / (dH + 10f))
        // ฉากทึบ: แตะเพื่อปิด และรับนิ้วไว้ทั้งหมด พื้นหลังจึงเลื่อนไม่ได้ตอนเมนูเปิด
        Box(Modifier.fillMaxSize().background(Color(0xFF071B3D).copy(alpha = 0.5f * min(1f, tv * 1.6f)))
            .pointerInput(Unit) { detectTapGestures { onClose() } })
        Box(
            Modifier.align(Alignment.CenterEnd).size(dW.dp, dH.dp)
                .graphicsLayer { scaleX = fit; scaleY = fit; transformOrigin = TransformOrigin(1f, 0.5f) }
                .pointerInput(Unit) { detectTapGestures { } }
        ) {
            val pull = dSeg(tv, 0f, .3f)
            val tall = dLin(tv, .46f, .72f)
            val sq = dSeg(tv, .68f, .82f)
            val snap = dJelly(dLin(tv, .68f, 1f))
            val gooOn: Boolean = Build.VERSION.SDK_INT >= 31 && tv > .02f && sq < .98f
            val blurSd: Float = 8f * dSeg(tv, .02f, .14f) * (1f - sq)
            Canvas(
                Modifier.fillMaxSize().graphicsLayer {
                    if (gooOn && blurSd > 0.3f && Build.VERSION.SDK_INT >= 31) {
                        val px: Float = blurSd * (size.width / dW)
                        val blur = android.graphics.RenderEffect.createBlurEffect(px, px, android.graphics.Shader.TileMode.DECAL)
                        val cm = android.graphics.ColorMatrix(floatArrayOf(1f, 0f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 0f, 22f, -2550f))
                        renderEffect = android.graphics.RenderEffect.createColorFilterEffect(android.graphics.ColorMatrixColorFilter(cm), blur).asComposeRenderEffect()
                    } else renderEffect = null
                }
            ) {
                val u: Float = size.width / dW
                val k: Float = 1f - dSeg(tv, .18f, .38f)
                val z: Float = 60f * (.4f + .6f * k)
                val pp: Float = 26f * k + sin(time * 2.5f) * 2f * k
                if (k > 0f) {
                    val h = Path()
                    h.moveTo((dW + 6f) * u, (cy - z) * u)
                    h.cubicTo(dW * u, (cy - z / 2f) * u, (dW - pp) * u, (cy - z * .45f) * u, (dW - pp) * u, cy * u)
                    h.cubicTo((dW - pp) * u, (cy + z * .45f) * u, dW * u, (cy + z / 2f) * u, (dW + 6f) * u, (cy + z) * u)
                    h.close()
                    drawPath(h, DropFill)
                }
                val cx: Float = dLerp(dW - 12f, cxf, dJelly(dLin(tv, 0f, .36f)))
                val jig: Float = sin(dLin(tv, .22f, .5f) * PI.toFloat() * 3f) * 6f * (1f - dLin(tv, .22f, .5f))
                var a: Float = dLerp(dLerp(12f, 42f, pull), 30f, dSeg(tall, 0f, 1f)) + jig
                var b: Float = dLerp(dLerp(12f, 42f, pull), bF + 8f, dSeg(tall, 0f, 1f)) - jig
                a = dLerp(a, aF, snap); b = dLerp(b, bF, snap)
                if (tv > .01f) drawPath(blobPath(cx, cy, a, b, dLerp(2f, 40f, sq), 2.5f * dSeg(tv, .05f, .2f) * (1f - sq), time, u), DropFill)
                val split: Float = dSeg(tv, .56f, .76f)
                val r: Float = 15f * dSeg(tv, .54f, .62f) * (1f - dSeg(tv, .77f, .88f))
                if (r > 0.1f) {
                    drawCircle(DropFill, r * u, Offset(cxf * u, (cy - dLerp(bF * .82f, bF * 1.31f, split)) * u))
                    drawCircle(DropFill, r * u, Offset(cxf * u, (cy + dLerp(bF * .82f, bF * 1.31f, split)) * u))
                }
            }
            Canvas(Modifier.fillMaxSize()) {
                val u: Float = size.width / dW
                val cx: Float = dLerp(dW - 12f, cxf, dJelly(dLin(tv, 0f, .36f)))
                val rg: Float = dSeg(tv, .18f, .34f) * (1f - dSeg(tv, .6f, .74f))
                if (rg > 0.01f) {
                    val sc: Float = .6f + .4f * rg
                    rotate(time * 90f, Offset(cx * u, cy * u)) {
                        drawCircle(Color(0xFF7FB0FF).copy(alpha = rg), 58f * sc * u, Offset(cx * u, cy * u),
                            style = Stroke(4f * u, pathEffect = PathEffect.dashPathEffect(floatArrayOf(2f * u, 9f * u))))
                        drawCircle(Color(0xFF7FB0FF).copy(alpha = rg), 70f * sc * u, Offset(cx * u, cy * u),
                            style = Stroke(1.5f * u, pathEffect = PathEffect.dashPathEffect(floatArrayOf(60f * u, 26f * u))))
                    }
                }
                if (tv > .8f) {
                    val c: Float = dJelly(dLin(tv, .8f, 1f))
                    val w: Float = 18f * c
                    val h: Float = 7f * c
                    val up = Path(); up.moveTo((cxf - w) * u, (yu + h) * u); up.lineTo(cxf * u, (yu - h) * u); up.lineTo((cxf + w) * u, (yu + h) * u)
                    val dn = Path(); dn.moveTo((cxf - w) * u, (yd - h) * u); dn.lineTo(cxf * u, (yd + h) * u); dn.lineTo((cxf + w) * u, (yd - h) * u)
                    val st = Stroke(3f * u, cap = StrokeCap.Round)
                    drawPath(up, DropFill, style = st); drawPath(dn, DropFill, style = st)
                    val f: Float = dLin(tv, .82f, 1f)
                    val g: Float = f * 26f
                    drawRoundRect(Color.White.copy(alpha = 1f - f), Offset((cxf - aF - g) * u, (cy - bF - g) * u), Size((aF * 2f + g * 2f) * u, (2f * bF + g * 2f) * u),
                        CornerRadius(8f * u), style = Stroke(1.5f * u))
                }
            }
            if (tv >= .9f) {
                val la: Float = dSeg(tv, .9f, 1f)
                val inter = remember { MutableInteractionSource() }
                Box(Modifier.offset((cxf - 40f).dp, (yu - 22f).dp).size(80.dp, 44.dp).clickable(interactionSource = inter, indication = null) {
                    scope.launch { ls.animateScrollBy(-92f * dens) }
                })
                Box(Modifier.offset((cxf - 40f).dp, (yd - 22f).dp).size(80.dp, 44.dp).clickable(interactionSource = inter, indication = null) {
                    scope.launch { ls.animateScrollBy(92f * dens) }
                })
                Column(Modifier.offset((cxf - aF).dp, (cy - bF + 6f).dp).size((2f * aF).dp, (2f * bF - 12f).dp).graphicsLayer { alpha = la }.verticalScroll(ls)) {
                    Row(Modifier.fillMaxWidth().height(40.dp).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        PathIcon(DropIc.USER, DropSub, 18.dp, stroke = true)
                        Spacer(Modifier.width(10.dp))
                        Text(who.ifEmpty { "เมนูของฉัน" }, fontSize = 11.5.sp, color = DropSub, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    for (row in items) {
                        val cb = row.content
                        if (cb != null) { cb(); continue }
                        val tint: Color = if (row.current) Color.White else DropInk
                        Row(
                            Modifier.fillMaxWidth().height(46.dp).background(if (row.current) N.B700 else Color.Transparent)
                                .clickable { row.onClick() }.padding(horizontal = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            PathIcon(row.icon, tint, 18.dp, stroke = true)
                            Spacer(Modifier.width(10.dp))
                            Text(row.label, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = tint, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                            if (row.badge > 0) Box(Modifier.defaultMinSize(minWidth = 16.dp).height(16.dp).clip(RoundedCornerShape(9.dp)).background(N.Red500).padding(horizontal = 4.dp), contentAlignment = Alignment.Center) {
                                Text(if (row.badge > 99) "99+" else row.badge.toString(), fontSize = 9.5.sp, lineHeight = 10.sp, fontWeight = FontWeight.Bold, color = Color.White)
                            }
                        }
                    }
                }
            }
        }
    }
}
