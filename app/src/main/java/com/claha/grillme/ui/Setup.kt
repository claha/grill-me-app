package com.claha.grillme.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.claha.grillme.R
import com.claha.grillme.speech.SpeechModelState

/** The user has to act or wait for a download. Loading only takes a moment, so it is not a setup step. */
internal val SpeechModelState.needsSetup: Boolean
    get() = this != SpeechModelState.Ready && this != SpeechModelState.Loading

@Composable
internal fun SpeechModelSetup(state: SpeechModelState, onDownload: () -> Unit) {
    when (state) {
        SpeechModelState.Missing -> SetupStep(
            title = stringResource(R.string.speech_needed_title),
            text = stringResource(R.string.speech_needed_text),
            action = stringResource(R.string.speech_download),
            onAction = onDownload,
        )
        is SpeechModelState.Failed -> SetupStep(
            title = stringResource(R.string.speech_failed_title),
            text = state.message,
            action = stringResource(R.string.try_again),
            onAction = onDownload,
        )
        is SpeechModelState.Downloading -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SetupTitle(stringResource(R.string.speech_downloading_title))
            if (state.totalBytes > 0) {
                val progress = (state.downloadedBytes.toFloat() / state.totalBytes).coerceIn(0f, 1f)
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                    trackColor = MaterialTheme.colorScheme.outlineVariant,
                    drawStopIndicator = {},
                )
                SetupText(
                    stringResource(
                        R.string.speech_download_progress,
                        state.downloadedBytes / 1_000_000,
                        state.totalBytes / 1_000_000,
                    ),
                )
            } else {
                SetupText(stringResource(R.string.speech_download_starting))
            }
        }
        SpeechModelState.Loading, SpeechModelState.Ready -> Unit
    }
}

/** [primary] is false when another step above it should be done first. */
@Composable
internal fun ProviderSetup(onOpenSettings: () -> Unit, primary: Boolean = true) {
    SetupStep(
        title = stringResource(R.string.provider_needed_title),
        text = stringResource(R.string.provider_needed_text),
        action = stringResource(R.string.open_settings),
        onAction = onOpenSettings,
        primary = primary,
    )
}

/** A title, an explanation and the one thing to do about it. Also used for failures. */
@Composable
internal fun SetupStep(
    title: String,
    text: String,
    action: String,
    onAction: () -> Unit,
    primary: Boolean = true,
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        SetupTitle(title)
        SetupText(text)
        val modifier = Modifier.padding(top = 8.dp).heightIn(min = 48.dp)
        if (primary) {
            Button(onClick = onAction, modifier = modifier) { Text(action) }
        } else {
            OutlinedButton(onClick = onAction, modifier = modifier) { Text(action) }
        }
    }
}

@Composable
private fun SetupTitle(text: String) = Text(
    text,
    modifier = Modifier.semantics {
        heading()
        liveRegion = LiveRegionMode.Polite
    },
    style = MaterialTheme.typography.titleMedium,
)

@Composable
private fun SetupText(text: String) = Text(
    text,
    color = MaterialTheme.colorScheme.onSurfaceVariant,
    style = MaterialTheme.typography.bodyMedium,
)

/** One line saying what is going on, read aloud when it changes. */
@Composable
internal fun StatusLine(text: String, working: Boolean, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier.heightIn(min = 24.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // A spinner that cannot spin is just a stray dot; the text says enough.
        val motion = rememberCoroutineScope().coroutineContext[MotionDurationScale]?.scaleFactor
        if (working && motion != 0f) {
            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
        }
        Text(
            text,
            modifier = Modifier
                .weight(1f, fill = false)
                .semantics { liveRegion = LiveRegionMode.Polite },
            textAlign = if (working) TextAlign.Start else TextAlign.Center,
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}
