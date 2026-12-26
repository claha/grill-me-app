package com.claha.grillme.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.claha.grillme.R
import com.claha.grillme.session.SessionSummary
import com.claha.grillme.speech.SpeechModelState

/** The interview screen without a session. [onStart] is only offered when an interview can really start. */
@Composable
internal fun WelcomeScreen(
    state: InterviewUiState,
    actions: InterviewActions,
    microphoneDenied: Boolean,
    onStart: () -> Unit,
) {
    Page {
        TopBar(stringResource(R.string.app_name)) {
            BarButton(
                Icons.AutoMirrored.Filled.List,
                stringResource(R.string.saved_interviews),
                actions::openSessions,
            )
            BarButton(Icons.Default.Settings, stringResource(R.string.settings), actions::openSettings)
        }
        val setupNeeded = state.speechModel.needsSetup || !state.configured
        val scroll = rememberScrollState()
        if (setupNeeded && state.resumable == null) {
            Introduction(state, actions, setupNeeded, scroll)
        } else {
            DockLayout(
                // Shows that there is more text under the buttons.
                divider = scroll.canScrollForward,
                dock = {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = PageMargin, vertical = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        val problem = if (microphoneDenied) stringResource(R.string.mic_denied) else state.notice
                        if (problem != null) StatusLine(problem, working = false)
                        state.resumable?.let { ContinueButton(it) { actions.openSession(it.id) } }
                        when {
                            setupNeeded -> Unit
                            state.speechModel == SpeechModelState.Loading -> StatusLine(
                                stringResource(R.string.speech_loading),
                                working = true,
                                modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
                            )
                            else -> Button(
                                onClick = onStart,
                                modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
                            ) {
                                Text(stringResource(R.string.start_interview))
                            }
                        }
                    }
                },
            ) {
                Introduction(state, actions, setupNeeded, scroll)
            }
        }
    }
}

@Composable
private fun Introduction(
    state: InterviewUiState,
    actions: InterviewActions,
    setupNeeded: Boolean,
    scroll: ScrollState,
) {
    Column(
        modifier = Modifier
            .verticalScroll(scroll)
            .padding(start = PageMargin, end = PageMargin, top = 24.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(
            stringResource(R.string.tagline),
            modifier = Modifier.semantics { heading() },
            style = MaterialTheme.typography.displaySmall,
        )
        Text(
            stringResource(R.string.intro),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyLarge,
        )
        if (setupNeeded) {
            Setup(state, actions, modifier = Modifier.padding(top = 16.dp))
        }
        Steps(modifier = Modifier.padding(top = 16.dp))
        if (state.webSearchHint && !setupNeeded) {
            WebSearchHint(actions::openWebSearchSettings, actions::dismissWebSearchHint)
        }
    }
}

@Composable
private fun WebSearchHint(onTurnOn: () -> Unit, onDismiss: () -> Unit) {
    Column {
        Text(
            stringResource(R.string.web_search_hint),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium,
        )
        // Buttons have 12 dp of their own space, so their text lines up with the line above.
        FlowRow(modifier = Modifier.offset(x = (-12).dp)) {
            TextButton(onClick = onTurnOn, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(stringResource(R.string.web_search_turn_on))
            }
            TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(stringResource(R.string.dismiss))
            }
        }
    }
}

/** Only what is still missing. The first step that waits for the user gets the filled button. */
@Composable
private fun Setup(state: InterviewUiState, actions: InterviewActions, modifier: Modifier = Modifier) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(
            stringResource(R.string.before_you_start),
            modifier = Modifier.semantics { heading() },
            style = MaterialTheme.typography.headlineSmall,
        )
        if (state.speechModel.needsSetup) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            SpeechModelSetup(state.speechModel, actions::downloadSpeechModel)
        }
        if (!state.configured) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            ProviderSetup(
                onOpenSettings = actions::openSettings,
                primary = !state.speechModel.needsSetup || state.speechModel is SpeechModelState.Downloading,
            )
        }
    }
}

@Composable
private fun ContinueButton(session: SessionSummary, onClick: () -> Unit) {
    OutlinedButton(onClick = onClick, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(stringResource(R.string.continue_interview))
            Text(
                session.displayTitle(),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

@Composable
private fun Steps(modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainer,
        // Card and page colours are close, so the card needs an outline.
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            listOf(R.string.step_talk, R.string.step_answer, R.string.step_summary)
                .forEachIndexed { index, step ->
                    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        Text("${index + 1}", style = MaterialTheme.typography.titleMedium)
                        Text(stringResource(step), style = MaterialTheme.typography.bodyLarge)
                    }
                }
        }
    }
}
