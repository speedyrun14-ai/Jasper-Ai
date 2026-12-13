package com.example

import android.content.Intent
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.lifecycleScope
import com.example.core.configureAppCheck
import com.example.notifications.JasperNotificationHelper
import com.example.ui.navigation.JasperApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isNavigationBarContrastEnforced = false
        }
        dispatchNotificationIntent(intent)
        lifecycleScope.launch(Dispatchers.IO) {
            configureAppCheck(applicationContext, intent)
        }
        setContent {
            JasperApp()
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.hasExtra("FIREBASE_APPCHECK_DEBUG_TOKEN")) {
            lifecycleScope.launch(Dispatchers.IO) {
                configureAppCheck(applicationContext, intent)
            }
        }
        dispatchNotificationIntent(intent)
    }

    private fun dispatchNotificationIntent(intent: Intent?) {
        val target = JasperNotificationHelper.parseLaunchTarget(intent) ?: return
        (applicationContext as? JasperApplication)?.setNotificationLaunchTarget(target)
    }
}
