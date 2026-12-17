package com.nimit.delivery

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import com.nimit.delivery.ui.ChatAlerts
import com.nimit.delivery.ui.ChatBannerHost
import com.nimit.delivery.ui.RiderNav

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        ChatAlerts.handleIntent(intent)
        setContent { Box(Modifier.fillMaxSize()) { RiderNav(); ChatBannerHost("rider") } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        ChatAlerts.handleIntent(intent)
    }
}
