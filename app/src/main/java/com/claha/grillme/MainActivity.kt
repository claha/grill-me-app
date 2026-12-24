package com.claha.grillme

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.claha.grillme.ui.GrillMeTheme
import com.claha.grillme.ui.InterviewActions
import com.claha.grillme.ui.InterviewScreen
import com.claha.grillme.ui.InterviewUiState

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            GrillMeTheme {
                InterviewScreen(InterviewUiState(), NoActions)
            }
        }
    }
}

/** Placeholder until the screens are connected to the app. */
private object NoActions : InterviewActions {
    override fun startInterview() = Unit
    override fun startRecording() = Unit
    override fun stopRecording() = Unit
    override fun skipQuestion() = Unit
    override fun sendRound() = Unit
    override fun finish() = Unit
    override fun retry() = Unit
    override fun closeInterview() = Unit
    override fun openSession(id: String) = Unit
    override fun shareSession(id: String) = Unit
    override fun downloadSpeechModel() = Unit
    override fun setShowCleaned(showCleaned: Boolean) = Unit
    override fun openSettings() = Unit
    override fun openSessions() = Unit
}
