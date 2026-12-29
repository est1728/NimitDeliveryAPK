package com.nimit.delivery

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import com.nimit.delivery.ui.AppTheme
import com.nimit.delivery.ui.CustomerBannerHost
import com.nimit.delivery.ui.CustomerPush
import com.nimit.delivery.ui.NimitNav

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        AppTheme.init(applicationContext)
        CustomerPush.handleIntent(intent)
        setContent { Box(Modifier.fillMaxSize()) { NimitNav(); CustomerBannerHost() } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        CustomerPush.handleIntent(intent)
    }
}
