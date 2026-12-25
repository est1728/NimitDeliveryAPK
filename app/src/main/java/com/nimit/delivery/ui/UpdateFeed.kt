package com.nimit.delivery.ui

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

private const val FEED_REPO = "est1728/NimitDelivery-releases"

private fun feedGet(url: String): String? {
    val c = URL(url).openConnection() as HttpURLConnection
    try {
        c.connectTimeout = 8000
        c.readTimeout = 8000
        c.setRequestProperty("Accept", "application/vnd.github+json")
        return if (c.responseCode == 200) c.inputStream.bufferedReader().readText() else null
    } finally {
        c.disconnect()
    }
}

/**
 * หา release ล่าสุดที่ tag ขึ้นต้นด้วย prefix (นับ prerelease ด้วย) คืน (เลข build, ลิงก์ APK)
 * หาเลข build สูงสุดจากรายชื่อ "แท็ก" (ไม่พึ่งลำดับของรายการรีลีส เพราะทุกแท็กชี้คอมมิตเดียวกัน ลำดับเลยสลับมั่ว
 * และรีลีสรวมทุกแอปเกิน 30 รายการ อ่านหน้าแรกอย่างเดียวจะไม่เห็นบิลด์ใหม่) แล้วค่อยดึงรีลีสของแท็กนั้นเพื่อเอาลิงก์ APK
 */
suspend fun fetchByPrefix(prefix: String): Pair<Int, String>? {
    return withContext<Pair<Int, String>?>(Dispatchers.IO) {
        try {
            var best: Int = -1
            var page: Int = 1
            while (page <= 20) {
                val body: String = feedGet("https://api.github.com/repos/$FEED_REPO/git/matching-refs/tags/$prefix?per_page=100&page=$page") ?: return@withContext null
                val refs = JSONArray(body)
                for (i in 0 until refs.length()) {
                    val n: Int = refs.getJSONObject(i).getString("ref").removePrefix("refs/tags/$prefix").toIntOrNull() ?: continue
                    if (n > best) best = n
                }
                if (refs.length() < 100) break
                page++
            }
            if (best < 0) return@withContext null
            val rel = JSONObject(feedGet("https://api.github.com/repos/$FEED_REPO/releases/tags/$prefix$best") ?: return@withContext null)
            val assets = rel.getJSONArray("assets")
            var url: String = ""
            for (k in 0 until assets.length()) {
                val a = assets.getJSONObject(k)
                if (a.getString("name").endsWith(".apk")) {
                    url = a.getString("browser_download_url")
                    break
                }
            }
            if (url.isEmpty()) null else Pair<Int, String>(best, url)
        } catch (_: Exception) {
            null
        }
    }
}
