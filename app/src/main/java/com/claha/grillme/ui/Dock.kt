package com.claha.grillme.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.claha.grillme.R
import com.claha.grillme.interview.InterviewState
import com.claha.grillme.session.Awaiting
import com.claha.grillme.speech.DictationState
import com.claha.grillme.speech.SpeechModelState

/** What the pinned controls are for right now. */
internal enum class Dock { Finished, Provider, Failure, SpeechModel, Talk }

internal val InterviewUiState.idle: Boolean
    get() = !interview.busy && dictation == DictationState.Idle

internal val InterviewUiState.dock: Dock
    get() = when {
        interview.session?.finished == true -> Dock.Finished
        !idle -> Dock.Talk
        !configured -> Dock.Provider
        interview.failure != null -> Dock.Failure
        speechModel.needsSetup -> Dock.SpeechModel
        else -> Dock.Talk
    }

@Composable
internal fun InterviewDock(
    state: InterviewUiState,
    actions: InterviewActions,
    microphoneDenied: Boolean,
    onTalk: () -> Unit,
    onSendAnswers: () -> Unit,
    onStartNew: () -> Unit,
) {
    Box(Modifier.fillMaxWidth().padding(horizontal = PageMargin, vertical = 16.dp)) {
        when (state.dock) {
            Dock.Finished -> FinishedControls(
                onShare = { state.interview.session?.let { actions.shareSession(it.id) } },
                onStartNew = onStartNew,
            )
            Dock.Provider -> ProviderSetup(actions::openSettings)
            Dock.Failure -> SetupStep(
                title = stringResource(
                    if (state.interview.session?.awaiting == Awaiting.Summary) {
                        R.string.failure_summary
                    } else {
                        R.string.failure_round
                    },
                ),
                text = state.interview.failure.orEmpty(),
                action = stringResource(R.string.try_again),
                onAction = actions::retry,
            )
            Dock.SpeechModel -> SpeechModelSetup(state.speechModel, actions::downloadSpeechModel)
            Dock.Talk -> TalkControls(
                state = state,
                status = state.status(microphoneDenied),
                onTalk = onTalk,
                onStop = actions::stopRecording,
                onSkip = actions::skipQuestion,
                onSendAnswers = onSendAnswers,
            )
        }
    }
}

@Composable
private fun InterviewUiState.status(microphoneDenied: Boolean): String = when {
    dictation is DictationState.Recording -> stringResource(R.string.status_listening)
    dictation == DictationState.Transcribing -> stringResource(R.string.status_transcribing)
    interview.lookingUp -> stringResource(R.string.status_looking_up)
    interview.busy -> stringResource(
        if (interview.session?.awaiting == Awaiting.Summary) R.string.status_summary else R.string.status_thinking,
    )
    speechModel == SpeechModelState.Loading -> stringResource(R.string.speech_loading)
    microphoneDenied -> stringResource(R.string.mic_denied)
    notice != null -> notice
    else -> stringResource(interview.hint())
}

private fun InterviewState.hint(): Int = when {
    session?.activeRound != null -> R.string.status_answer
    session?.messages.isNullOrEmpty() -> R.string.status_begin
    else -> R.string.status_add
}

@Composable
private fun TalkControls(
    state: InterviewUiState,
    status: String,
    onTalk: () -> Unit,
    onStop: () -> Unit,
    onSkip: () -> Unit,
    onSendAnswers: () -> Unit,
) {
    val recording = state.dictation as? DictationState.Recording
    val round = state.interview.session?.activeRound
    val fontScale = LocalDensity.current.fontScale
    val buttonSize = if (fontScale > 1.4f) 112.dp else 104.dp

    val skip = @Composable {
        TextButton(onClick = onSkip, enabled = state.idle, modifier = Modifier.heightIn(min = 48.dp)) {
            Text(stringResource(R.string.skip))
        }
    }
    val send = @Composable {
        TextButton(onClick = onSendAnswers, enabled = state.idle, modifier = Modifier.heightIn(min = 48.dp)) {
            Text(stringResource(R.string.send_answers), textAlign = TextAlign.Center)
        }
    }
    // For a single question, skipping it and sending the round are the same thing.
    val canSend = round != null && round.questions.size > 1

    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        StatusLine(
            status,
            working = state.interview.busy || state.dictation == DictationState.Transcribing ||
                state.speechModel == SpeechModelState.Loading,
            modifier = Modifier.padding(bottom = 12.dp),
        )
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val beside = (maxWidth - buttonSize) / 2 >= 80.dp * fontScale
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Box(contentAlignment = Alignment.Center) {
                    if (recording != null) {
                        LevelWave(
                            level = recording.level,
                            centreGap = buttonSize,
                            modifier = Modifier.fillMaxWidth().height(72.dp),
                        )
                    }
                    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        val sides = beside && round != null && recording == null
                        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { if (sides) skip() }
                        TalkButton(
                            recording = recording != null,
                            enabled = recording != null || (state.idle && state.speechModel == SpeechModelState.Ready),
                            onClick = if (recording != null) onStop else onTalk,
                            modifier = Modifier.size(buttonSize),
                        )
                        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { if (sides && canSend) send() }
                    }
                }
                // Stays in place while recording, so the Stop button is where Talk was.
                if (!beside && round != null) {
                    FlowRow(
                        modifier = Modifier.padding(top = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                    ) {
                        skip()
                        if (canSend) send()
                    }
                }
            }
        }
    }
}

/** Round, with a ring that thickens while recording. The icon and label change too. */
@Composable
private fun TalkButton(recording: Boolean, enabled: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val ring = if (recording) BorderStroke(2.dp, colors.primary) else BorderStroke(1.dp, colors.outlineVariant)
    val clickLabel = stringResource(if (recording) R.string.stop_recording else R.string.start_recording)
    Button(
        onClick = onClick,
        enabled = enabled,
        shape = CircleShape,
        contentPadding = PaddingValues(0.dp),
        modifier = modifier
            .border(ring, CircleShape)
            .padding(8.dp)
            .semantics { onClick(label = clickLabel, action = null) },
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(painterResource(if (recording) R.drawable.ic_stop else R.drawable.ic_mic), contentDescription = null)
            Text(stringResource(if (recording) R.string.stop else R.string.talk))
        }
    }
}

@Composable
private fun FinishedControls(onShare: () -> Unit, onStartNew: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = onShare, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
            Text(stringResource(R.string.share))
        }
        OutlinedButton(onClick = onStartNew, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
            Text(stringResource(R.string.start_new_interview), textAlign = TextAlign.Center)
        }
    }
}
