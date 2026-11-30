package com.nimit.delivery.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.navigation.NavBackStackEntry
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.nimit.delivery.data.RiderStore

/**
 * แอปแอดมินเปิดหน้าไรเดอร์คนนี้ในแอปโดยตรง (ไม่ล็อกอิน ไม่แชร์ตำแหน่งเครื่องแอดมิน ไม่เปิดเสียงงานใหม่)
 * ใช้หน้าจอชุดเดียวกับแอปไรเดอร์
 */
@Composable
fun RiderEmbed(riderId: String, onExit: () -> Unit) {
    val nav = rememberNavController()
    val store: RiderStore = remember(riderId) { RiderStore(riderId) }
    DisposableEffect(store) {
        store.start()
        onDispose { store.stop() }
    }
    NavHost(nav, startDestination = "home") {
        composable("home") {
            RiderHome(
                store = store,
                onOpenOrder = { id: String, hist: Boolean -> nav.navigate("order/" + id + "/" + hist) },
                onOpenChat = { id: String -> nav.navigate("chat/" + id) },
                onStatement = { nav.navigate("statement") },
                onWallet = { nav.navigate("wallet") },
                onShift = { nav.navigate("shift") },
                onAccount = { nav.navigate("account") },
                onReviews = { nav.navigate("reviews/rider/" + riderId) },
                onLogout = onExit
            )
        }
        composable("order/{id}/{hist}") { e: NavBackStackEntry ->
            val id: String = e.arguments?.getString("id") ?: ""
            val hist: Boolean = e.arguments?.getString("hist") == "true"
            RiderOrderScreen(store, id, hist, onBack = { nav.popBackStack() }, onChat = { nav.navigate("chat/" + id) })
        }
        composable("chat/{orderId}") { e: NavBackStackEntry ->
            ChatScreen(e.arguments?.getString("orderId") ?: "", "rider", { nav.popBackStack() })
        }
        composable("statement") { RiderStatementScreen(store, { nav.popBackStack() }) }
        composable("wallet") { RiderWalletScreen(store, { nav.popBackStack() }) }
        composable("shift") { RiderShiftScreen(store, { nav.popBackStack() }) }
        composable("account") { RiderAccountScreen(store, { nav.popBackStack() }) }
        reviewsRoute(nav)
    }
}
