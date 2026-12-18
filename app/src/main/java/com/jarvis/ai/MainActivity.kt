package com.jarvis.ai

import android.graphics.Color
import android.os.Bundle
import androidx.fragment.app.FragmentActivity
import com.jarvis.ai.data.Prefs
import com.jarvis.ai.ui.LockGate
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import android.content.Intent
import com.jarvis.ai.voice.WakeService
import com.jarvis.ai.voice.WakeStatus
import com.jarvis.ai.ui.JarvisApp
import com.jarvis.ai.ui.JarvisTheme

/** The app starts here. */
class MainActivity : FragmentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Light icons in the status and navigation bars, because our background is black.
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )
        takeCommand(intent)
        setContent { JarvisTheme { LockGate(this, Prefs(this)) { JarvisApp() } } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        takeCommand(intent)
    }

    /** A notification tap can hand over a spoken command that needs this screen. */
    private fun takeCommand(intent: Intent?) {
        intent?.getStringExtra(WakeService.EXTRA_COMMAND)?.let {
            WakeStatus.pendingCommand = it
            intent.removeExtra(WakeService.EXTRA_COMMAND)
        }
    }
}
