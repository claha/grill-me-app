package com.claha.grillme.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.keepScreenOn
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.claha.grillme.R
import com.claha.grillme.session.Answer
import com.claha.grillme.session.Session
import com.claha.grillme.speech.DictationState

/** The welcome screen without a session, otherwise the interview or its summary. */
@Composable
fun InterviewScreen(state: InterviewUiState, actions: InterviewActions) {
    MicrophoneGate(
        onGranted = { use ->
            when (use) {
                MicrophoneUse.StartInterview -> actions.startInterview()
                MicrophoneUse.StartRecording -> actions.startRecording()
            }
        },
    ) { denied, request ->
        val session = state.interview.session
        if (session == null) {
            WelcomeScreen(state, actions, denied, onStart = { request(MicrophoneUse.StartInterview) })
        } else {
            OpenInterview(state, session, actions, denied, request)
        }
    }
}

private enum class Confirmation { SendAnswers, Finish, Discard }

@Composable
private fun OpenInterview(
    state: InterviewUiState,
    session: Session,
    actions: InterviewActions,
    microphoneDenied: Boolean,
    requestMicrophone: (MicrophoneUse) -> Unit,
) {
    var confirmation by rememberSaveable { mutableStateOf<Confirmation?>(null) }
    val recording = state.dictation is DictationState.Recording
    val canFinish = state.idle && state.configured && state.interview.failure == null
    val finish = {
        if (session.activeRound == null) actions.finish() else confirmation = Confirmation.Finish
    }

    val close = {
        if (state.dictation == DictationState.Idle) {
            actions.closeInterview()
        } else {
            confirmation = Confirmation.Discard
        }
    }
    BackHandler(onBack = close)

    Page {
        TopBar(
            title = stringResource(R.string.app_name),
            onBack = close,
            backLabel = stringResource(R.string.close_interview),
        ) {
            // With no more questions, the conversation itself offers Finish.
            if (session.messages.isNotEmpty() && !session.finished && !state.interview.noMoreQuestions) {
                TextButton(onClick = finish, enabled = canFinish) { Text(stringResource(R.string.finish)) }
            }
            InterviewMenu(state.showCleaned, actions, enabled = state.dictation == DictationState.Idle)
        }
        if (state.interview.saveFailed) SaveWarning()
        DockLayout(
            divider = true,
            dock = {
                InterviewDock(
                    state = state,
                    actions = actions,
                    microphoneDenied = microphoneDenied,
                    onTalk = { requestMicrophone(MicrophoneUse.StartRecording) },
                    onSendAnswers = { confirmation = Confirmation.SendAnswers },
                    onStartNew = {
                        // The welcome screen explains what is missing.
                        if (state.configured && !state.speechModel.needsSetup) {
                            requestMicrophone(MicrophoneUse.StartInterview)
                        } else {
                            actions.closeInterview()
                        }
                    },
                )
            },
        ) {
            // A long answer without touching the phone must not end with the screen turning off.
            Box(if (recording) Modifier.keepScreenOn() else Modifier) {
                ConversationView(session, state.showCleaned, state.interview.noMoreQuestions, canFinish, finish)
            }
        }
    }

    val unanswered = session.activeRound?.answers?.count { it !is Answer.Spoken } ?: 0
    val dismiss = { confirmation = null }
    when (confirmation) {
        Confirmation.SendAnswers -> ConfirmDialog(
            title = stringResource(R.string.send_title),
            text = pluralStringResource(R.plurals.send_text, unanswered, unanswered),
            confirm = stringResource(R.string.send_answers),
            onConfirm = actions::sendRound,
            onDismiss = dismiss,
        )
        Confirmation.Finish -> ConfirmDialog(
            title = stringResource(R.string.finish_title),
            text = pluralStringResource(R.plurals.finish_text, unanswered, unanswered),
            confirm = stringResource(R.string.finish),
            onConfirm = actions::finish,
            onDismiss = dismiss,
        )
        Confirmation.Discard -> ConfirmDialog(
            title = stringResource(R.string.discard_title),
            text = stringResource(R.string.discard_text),
            confirm = stringResource(R.string.discard_confirm),
            onConfirm = actions::closeInterview,
            dismiss = stringResource(R.string.keep_talking),
            onDismiss = dismiss,
        )
        null -> Unit
    }
}

@Composable
private fun InterviewMenu(showCleaned: Boolean, actions: InterviewActions, enabled: Boolean) {
    var open by remember { mutableStateOf(false) }
    Box {
        BarButton(Icons.Default.MoreVert, stringResource(R.string.more_options), { open = true }, enabled)
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(
                text = { Text(stringResource(if (showCleaned) R.string.show_original else R.string.show_cleaned)) },
                onClick = {
                    open = false
                    actions.setShowCleaned(!showCleaned)
                },
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.settings)) },
                onClick = {
                    open = false
                    actions.openSettings()
                },
            )
        }
    }
}

@Composable
private fun SaveWarning() {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = PageMargin, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(Icons.Default.Warning, contentDescription = null)
        Text(
            stringResource(R.string.save_failed),
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Assertive },
            style = MaterialTheme.typography.titleSmall,
        )
    }
}
