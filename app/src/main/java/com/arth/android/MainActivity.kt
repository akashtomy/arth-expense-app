package com.arth.android

import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import com.arth.android.ui.AppRoot
import com.arth.android.ui.ArthTheme

class MainActivity : ComponentActivity() {
    private val resumeTick = mutableIntStateOf(0)
    private val pendingAlertId = mutableStateOf<String?>(null)
    private val sharedText = mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        handle(intent)
        val repo = ArthApp.get(this).repo
        setContent {
            val state by repo.state.collectAsState()
            LaunchedEffect(state.settings.blockScreenshots) {
                if (state.settings.blockScreenshots) window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
                else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
            }
            ArthTheme {
                AppRoot(repo = repo, resumeTick = resumeTick.intValue, pendingAlertId = pendingAlertId, sharedText = sharedText)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    override fun onResume() {
        super.onResume()
        resumeTick.intValue = resumeTick.intValue + 1
    }

    override fun onPause() {
        super.onPause()
        val repo = ArthApp.get(this).repo
        Thread { repo.saveNow() }.start()
    }

    private fun handle(intent: Intent?) {
        if (intent == null) return
        intent.getStringExtra(EXTRA_ALERT_ID)?.let { pendingAlertId.value = it }
        if (intent.getStringExtra(EXTRA_OPEN) == "review") sharedText.value = OPEN_REVIEW
        if (intent.action == Intent.ACTION_SEND && intent.type == "text/plain") {
            intent.getStringExtra(Intent.EXTRA_TEXT)?.let { sharedText.value = it }
        }
    }

    companion object {
        const val EXTRA_ALERT_ID = "alert_id"
        const val EXTRA_OPEN = "open"
        /** Marker passed through [sharedText] to open the review queue instead of the message tester. */
        const val OPEN_REVIEW = "\u0000open-review"
    }
}
