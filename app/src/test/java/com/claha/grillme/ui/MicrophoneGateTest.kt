package com.claha.grillme.ui

import android.Manifest
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.core.app.ActivityOptionsCompat
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [24, 35], qualifiers = "w400dp-h800dp-xhdpi")
class MicrophoneGateTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val calls = mutableListOf<String>()
    private val asked = mutableListOf<Any?>()

    /** What the user answers in the system prompt. */
    private var allow = false

    private val prompt = object : ActivityResultRegistry() {
        override fun <I, O> onLaunch(
            requestCode: Int,
            contract: ActivityResultContract<I, O>,
            input: I,
            options: ActivityOptionsCompat?,
        ) {
            asked += input
            dispatchResult(requestCode, allow)
        }
    }

    @Before
    fun show() {
        val owner = object : ActivityResultRegistryOwner {
            override val activityResultRegistry = prompt
        }
        compose.setContent {
            CompositionLocalProvider(LocalActivityResultRegistryOwner provides owner) {
                GrillMeTheme { InterviewScreen(interview(null), recordCalls(calls)) }
            }
        }
    }

    private fun canAskAgain(value: Boolean) = shadowOf(RuntimeEnvironment.getApplication().packageManager)
        .setShouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO, value)

    private fun tap(text: String) = compose.onNodeWithText(text).performClick()

    @Test
    fun explainsThenAsksThenStarts() {
        allow = true
        tap("Start interview")
        compose.onNodeWithText("The text goes to your AI provider", substring = true).assertIsDisplayed()
        assertEquals(emptyList<Any?>(), asked)
        tap("Continue")
        assertEquals(listOf<Any?>(Manifest.permission.RECORD_AUDIO), asked)
        assertEquals(listOf("startInterview()"), calls)
    }

    @Test
    fun notNowAsksNothing() {
        tap("Start interview")
        tap("Not now")
        assertEquals(emptyList<Any?>(), asked)
        assertEquals(emptyList<String>(), calls)
    }

    @Test
    fun whenDeniedTheUserCanTryAgain() {
        canAskAgain(true)
        tap("Start interview")
        tap("Continue")
        compose.onNodeWithText("Grill Me needs the microphone", substring = true).assertIsDisplayed()
        assertEquals(emptyList<String>(), calls)

        allow = true
        tap("Start interview")
        tap("Continue")
        assertEquals(listOf("startInterview()"), calls)
        compose.onNodeWithText("Grill Me needs the microphone", substring = true).assertDoesNotExist()
    }

    @Test
    fun whenBlockedItOpensTheAppSettings() {
        canAskAgain(false)
        tap("Start interview")
        tap("Continue")
        compose.onNodeWithText("The microphone is off").assertIsDisplayed()
        tap("Open app settings")
        val intent = shadowOf(compose.activity).nextStartedActivity
        assertEquals(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, intent.action)
        assertEquals("package:com.claha.grillme", intent.dataString)
        compose.onNodeWithText("The microphone is off").assertDoesNotExist()
        compose.onNodeWithText("Start interview").assertIsDisplayed()
    }
}
