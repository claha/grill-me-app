package com.claha.grillme.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.claha.grillme.R

/** What the user wanted to do with the microphone. An enum, so it survives a rotation during the system prompt. */
internal enum class MicrophoneUse { StartInterview, StartRecording }

private enum class MicrophoneDialog { Rationale, Blocked }

/**
 * Secures the microphone permission before [onGranted]. Gives [content] whether the last request
 * was denied, and a function that asks for the microphone.
 */
@Composable
internal fun MicrophoneGate(
    onGranted: (MicrophoneUse) -> Unit,
    content: @Composable (denied: Boolean, request: (MicrophoneUse) -> Unit) -> Unit,
) {
    val context = LocalContext.current
    val activity = LocalActivity.current
    var use by rememberSaveable { mutableStateOf(MicrophoneUse.StartRecording) }
    var dialog by rememberSaveable { mutableStateOf<MicrophoneDialog?>(null) }
    var denied by rememberSaveable { mutableStateOf(false) }

    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        denied = !granted
        if (granted) {
            onGranted(use)
        } else if (activity != null &&
            !ActivityCompat.shouldShowRequestPermissionRationale(activity, Manifest.permission.RECORD_AUDIO)
        ) {
            // Android will not ask again, so only the app settings can help.
            dialog = MicrophoneDialog.Blocked
        }
    }

    // The permission may have been given in the app settings.
    LifecycleResumeEffect(context) {
        if (context.canRecord()) denied = false
        onPauseOrDispose {}
    }

    content(denied) { requested ->
        if (context.canRecord()) {
            denied = false
            onGranted(requested)
        } else {
            use = requested
            dialog = MicrophoneDialog.Rationale
        }
    }

    when (dialog) {
        MicrophoneDialog.Rationale -> ConfirmDialog(
            title = stringResource(R.string.mic_title),
            text = stringResource(R.string.mic_text),
            confirm = stringResource(R.string.mic_continue),
            onConfirm = { launcher.launch(Manifest.permission.RECORD_AUDIO) },
            dismiss = stringResource(R.string.not_now),
            onDismiss = { dialog = null },
        )
        MicrophoneDialog.Blocked -> ConfirmDialog(
            title = stringResource(R.string.mic_blocked_title),
            text = stringResource(R.string.mic_blocked_text),
            confirm = stringResource(R.string.mic_open_app_settings),
            onConfirm = {
                context.startActivity(
                    Intent(
                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.fromParts("package", context.packageName, null),
                    ),
                )
            },
            dismiss = stringResource(R.string.not_now),
            onDismiss = { dialog = null },
        )
        null -> Unit
    }
}

private fun Context.canRecord() =
    ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
