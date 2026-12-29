package com.nimit.delivery.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.navArgument
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.nimit.delivery.data.Session
import org.json.JSONObject

// หน้าที่ยังไม่ได้แปลง (ทยอยเปลี่ยนเป็นหน้าจริงทีละหน้า)
private val pendingRoutes = listOf(
    "review",
)

@Composable
fun NimitNav() {
    val ctx = LocalContext.current
    val session = remember { Session(ctx) }
    val nav = rememberNavController()

    fun toShops() {
        val r = session.loginReturnRoute
        session.loginReturnRoute = null
        CustomerFcm.register(ctx)   // ล็อกอินแล้ว: ลงทะเบียนเครื่องนี้รับแจ้งเตือนสถานะออเดอร์
        nav.navigate(r ?: "shops") { popUpTo("login") { inclusive = true } }
    }

    // เคยล็อกอิน+ลงทะเบียนแล้ว -> เข้าหน้าช้อปเลย
    val startRoute = remember {
        val ok = try {
            !session.customerPhone.isNullOrEmpty() && JSONObject(session.customerData ?: "{}").optBoolean("registered", false)
        } catch (_: Exception) { false }
        if (ok) "shops" else "login"
    }

    UpdatePrompt()

    // เปิดแอปแล้วลงทะเบียนเครื่องรับ push (ถ้าล็อกอินอยู่) + นำทางตามแบนเนอร์/แจ้งเตือนที่แตะ
    LaunchedEffect(Unit) { CustomerFcm.register(ctx) }
    val openReq = CustomerPush.openRequest.value
    val curEntry by nav.currentBackStackEntryAsState()
    LaunchedEffect(openReq, curEntry) {
        val req = openReq ?: return@LaunchedEffect
        if (curEntry == null) return@LaunchedEffect
        CustomerPush.openRequest.value = null
        if (session.customerPhone.isNullOrEmpty()) return@LaunchedEffect   // ยังไม่ล็อกอิน
        val (id, chat) = req
        if (chat) { session.chatOrderId = id; nav.navigate("chat") }
        else if (!(curEntry?.destination?.route == "track/{orderId}" && curEntry?.arguments?.getString("orderId") == id)) nav.navigate("track/$id")
    }

    NavHost(
        nav, startDestination = startRoute,
        enterTransition = { slideInHorizontally(tween(260, easing = FastOutSlowInEasing)) { it } },
        exitTransition = { slideOutHorizontally(tween(260, easing = FastOutSlowInEasing)) { -it / 4 } },
        popEnterTransition = { slideInHorizontally(tween(260, easing = FastOutSlowInEasing)) { -it / 4 } },
        popExitTransition = { slideOutHorizontally(tween(260, easing = FastOutSlowInEasing)) { it } }
    ) {
        composable("login") {
            LoginScreen(
                session,
                onTerms = { nav.navigate("terms") },
                onPrivacy = { nav.navigate("privacy") },
                onNeedOtp = { nav.navigate("otp") },
                onLoggedIn = { toShops() },
                onNewCustomer = { nav.navigate("register") }
            )
        }
        composable("settings") { SettingsScreen(session) { nav.popBackStack() } }
        composable("terms") { LegalScreen("เงื่อนไขการใช้บริการ", CustomerLegal.VERSION, CustomerLegal.TERMS, "Terms of Service", CustomerLegal.TERMS_EN) { nav.popBackStack() } }
        composable("privacy") { LegalScreen("นโยบายข้อมูลส่วนบุคคล", CustomerLegal.VERSION, CustomerLegal.PRIVACY, "Privacy Policy", CustomerLegal.PRIVACY_EN) { nav.popBackStack() } }
        composable("otp") {
            OtpScreen(session, onBack = { nav.popBackStack() }) { registered ->
                if (registered) toShops()
                else nav.navigate("register") { popUpTo("otp") { inclusive = true } }
            }
        }
        composable("register") {
            RegisterScreen(session, onBack = { nav.popBackStack() }, onDone = { toShops() })
        }
        composable("address") {
            // กลับมาหน้าร้านแล้วโหลดใหม่ เพื่อให้ sidebar/ที่อยู่อัปเดตตามที่แก้
            val leave: () -> Unit = {
                session.newCustomer = null
                if (nav.previousBackStackEntry?.destination?.route == "shops") {
                    nav.navigate("shops") { popUpTo("shops") { inclusive = true } }
                } else if (!nav.popBackStack()) nav.navigate("shops")
            }
            AddressScreen(session, onBack = leave, onNext = leave)
        }
        composable("shops") {
            ShopsScreen(
                session,
                onOpenShop = { id, name -> session.selectedShopId = id; session.selectedShopName = name; nav.navigate("menu/$id") },
                onNavigate = { if (it == "__reload") nav.navigate("shops") { popUpTo("shops") { inclusive = true } } else nav.navigate(it) },
                onLogout = { CustomerFcm.unregister(ctx, session.customerPhone.orEmpty()); session.logout(); nav.navigate("login") { popUpTo(0) } }
            )
        }
        menuRoute(session, nav)
        cartRoute(session, nav)
        checkoutRoute(session, nav)
        trackRoute(session, nav)
        categoryRoute(session, nav)
        searchRoute(session, nav)
        couponRoute(session, nav)
        notificationsRoute(session, nav)
        reorderRoute(session, nav)
        chatRoute(session, nav)
        reviewsRoute(nav)
        socialRoute(session, nav)
        // หน้าที่ยังไม่ได้แปลงเป็นแอป: เปิดเว็บไซต์ในแอป (มีป้ายกำกับ) ใช้ nav.navigate("web/" + Uri.encode("ชื่อหน้า.html"))
        composable("web/{path}", arguments = listOf(navArgument("path") { type = NavType.StringType })) { entry ->
            val path = android.net.Uri.decode(entry.arguments?.getString("path").orEmpty()).ifEmpty { "shops.html" }
            WebPageScreen(session, path,
                onBack = { if (!nav.popBackStack()) nav.navigate("shops") },
                onHome = { if (!nav.popBackStack("shops", false)) nav.navigate("shops") })
        }
        pendingRoutes.forEach { r ->
            composable(r) { Pending(r) { nav.popBackStack() } }
        }
    }
}

@Composable
private fun Pending(name: String, onBack: () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text("หน้า $name กำลังแปลงเป็น Native")
        Spacer(Modifier.height(16.dp))
        Button(onClick = onBack) { Text("กลับ") }
    }
}
