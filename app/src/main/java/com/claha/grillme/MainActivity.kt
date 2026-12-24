package com.claha.grillme

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.claha.grillme.session.shareMarkdown
import com.claha.grillme.ui.GrillMeTheme
import com.claha.grillme.ui.InterviewScreen
import com.claha.grillme.ui.SessionsScreen
import com.claha.grillme.ui.SettingsScreen

class MainActivity : ComponentActivity() {
    private val viewModel: AppViewModel by viewModels {
        viewModelFactory { initializer { (application as GrillMeApplication).services.viewModel() } }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent { GrillMeTheme { GrillMeApp(viewModel) } }
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) viewModel.onAppHidden()
    }
}

@Composable
fun GrillMeApp(viewModel: AppViewModel) {
    val context = LocalContext.current
    val screen by viewModel.screen.collectAsStateWithLifecycle()
    val interview by viewModel.interviewState.collectAsStateWithLifecycle()

    LaunchedEffect(viewModel) { viewModel.shares.collect { shareMarkdown(context, it) } }
    // An open interview handles back itself, because it may have to ask first.
    BackHandler(enabled = screen != Screen.Interview) { viewModel.back() }

    when (screen) {
        Screen.Interview -> InterviewScreen(interview, viewModel.interviewActions)
        Screen.Sessions -> {
            val sessions by viewModel.sessionsState.collectAsStateWithLifecycle()
            SessionsScreen(sessions, viewModel.sessionsActions)
        }
        Screen.Settings -> {
            val settings by viewModel.settingsState.collectAsStateWithLifecycle()
            SettingsScreen(settings, viewModel.settingsActions)
        }
    }
}
