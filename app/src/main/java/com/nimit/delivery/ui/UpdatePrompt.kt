package com.nimit.delivery.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.core.content.pm.PackageInfoCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import com.google.firebase.Firebase
import com.google.firebase.firestore.firestore
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

private const val RELEASES_REPO = "est1728/NimitDelivery-releases"

/** เลขบิลด์ (tag/versionCode) -> เลขเวอร์ชันอ่านง่าย: 261 -> 1.26.1 (ต้องตรงกับ ver() ใน download.html) */
fun appVersionLabel(code: Int): String = "1." + (code / 10) + "." + (code % 10)

private class RemoteBuild(val code: Int, val url: String)

private suspend fun fetchLatest(): RemoteBuild? = withContext(Dispatchers.IO) {
    try {
        val c = URL("https://api.github.com/repos/$RELEASES_REPO/releases/latest").openConnection() as HttpURLConnection
        c.connectTimeout = 8000
        c.readTimeout = 8000
        c.setRequestProperty("Accept", "application/vnd.github+json")
        if (c.responseCode != 200) return@withContext null
        val j = JSONObject(c.inputStream.bufferedReader().readText())
        val code = j.getString("tag_name").removePrefix("build-").toIntOrNull() ?: return@withContext null
        val assets = j.getJSONArray("assets")
        var url = ""
        for (i in 0 until assets.length()) {
            val a = assets.getJSONObject(i)
            if (a.getString("name").endsWith(".apk")) { url = a.getString("browser_download_url"); break }
        }
        if (url.isEmpty()) null else RemoteBuild(code, url)
    } catch (_: Exception) { null }
}

private suspend fun downloadApk(ctx: Context, url: String, onProgress: (Float) -> Unit): File? = withContext(Dispatchers.IO) {
    try {
        val dir = File(ctx.cacheDir, "updates").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        val out = File(dir, "update.apk")
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 15000
        c.readTimeout = 30000
        val total = c.contentLengthLong
        c.inputStream.use { input ->
            out.outputStream().use { o ->
                val buf = ByteArray(64 * 1024)
                var done = 0L
                var last = 0L
                var n = input.read(buf)
                while (n >= 0) {
                    o.write(buf, 0, n)
                    done += n
                    if (total > 0 && done - last > 200_000) { last = done; onProgress(done.toFloat() / total) }
                    n = input.read(buf)
                }
            }
        }
        onProgress(1f)
        out
    } catch (_: Exception) { null }
}

private fun installApk(ctx: Context, f: File) {
    val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".fileprovider", f)
    ctx.startActivity(
        Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
    )
}

@Composable
fun UpdatePrompt(appName: String = "Nimit Delivery", tagPrefix: String? = null, minKey: String = "minBuild") {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var remote by remember { mutableStateOf<RemoteBuild?>(null) }
    var dismissed by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf<Float?>(null) }
    var failed by remember { mutableStateOf(false) }
    var needPerm by remember { mutableStateOf(false) }
    var forced by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        val cur = try { PackageInfoCompat.getLongVersionCode(ctx.packageManager.getPackageInfo(ctx.packageName, 0)).toInt() } catch (_: Exception) { Int.MAX_VALUE }
        val r: RemoteBuild? = if (tagPrefix == null) fetchLatest() else fetchByPrefix(tagPrefix)?.let { RemoteBuild(it.first, it.second) }
        if (r != null && r.code > cur) {
            remote = r
            // ผู้พัฒนาตั้งเลขบิลด์ขั้นต่ำที่ settings/app (minBuild / minBuildRider): ต่ำกว่านี้ต้องอัปเดตก่อนใช้งาน
            val min = try { Firebase.firestore.collection("settings").document("app").get().await().getLong(minKey) ?: 0L } catch (_: Exception) { 0L }
            forced = min > cur
        }
    }

    val r = remote
    if (r != null && !dismissed) {
        AlertDialog(
            onDismissRequest = { if (progress == null && !forced) dismissed = true },
            title = { Text(if (forced) "ต้องอัปเดตแอป" else "มีเวอร์ชันใหม่") },
            text = {
                Column {
                    Text(if (forced) "$appName เวอร์ชันนี้เก่าเกินไปจนใช้งานต่อไม่ได้ กรุณาอัปเดตเป็นเวอร์ชัน ${appVersionLabel(r.code)}" else "$appName เวอร์ชัน ${appVersionLabel(r.code)} พร้อมให้อัปเดตแล้ว")
                    if (needPerm) Text("\nกรุณาอนุญาต \"ติดตั้งแอปจากแหล่งที่ไม่รู้จัก\" ให้แอปนี้ แล้วกลับมากดอัปเดตอีกครั้ง")
                    if (failed) Text("\nดาวน์โหลดไม่สำเร็จ ลองใหม่อีกครั้ง")
                    val p = progress
                    if (p != null) {
                        Spacer(Modifier.height(12.dp))
                        LinearProgressIndicator(progress = { p }, modifier = Modifier.fillMaxWidth())
                    }
                }
            },
            confirmButton = {
                TextButton(enabled = progress == null, onClick = {
                    if (Build.VERSION.SDK_INT >= 26 && !ctx.packageManager.canRequestPackageInstalls()) {
                        needPerm = true
                        ctx.startActivity(
                            Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + ctx.packageName))
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        )
                    } else {
                        needPerm = false
                        failed = false
                        progress = 0f
                        scope.launch {
                            val f = downloadApk(ctx, r.url) { progress = it }
                            if (f == null) failed = true else installApk(ctx, f)
                            progress = null
                        }
                    }
                }) { Text(if (progress == null) "อัปเดต" else "กำลังโหลด…") }
            },
            dismissButton = {
                if (progress == null && !forced) TextButton(onClick = { dismissed = true }) { Text("ภายหลัง") }
            }
        )
    }
}
