package com.claha.grillme.ui

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextInputSelection
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.text.TextRange
import com.claha.grillme.settings.Settings
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [24, 35], qualifiers = "w400dp-h800dp-xhdpi")
class SettingsScreenTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val calls = mutableListOf<String>()
    private var state by mutableStateOf(SettingsUiState(Settings(endpoint = "https://a.test", model = "m1", apiKey = "secret"), canFetchModels = true))

    private fun show() = compose.setContent { GrillMeTheme { SettingsScreen(state, recordCalls(calls)) } }

    private fun field(label: String) = compose.onNode(hasSetTextAction() and hasText(label))

    private fun shown(label: String) =
        field(label).fetchSemanticsNode().config.getOrNull(SemanticsProperties.EditableText)?.text

    @Test
    fun saysThatInterviewsAreSentToTheEndpoint() {
        show()
        compose.onNodeWithText("Your interviews are sent as text to the endpoint", substring = true).assertIsDisplayed()
    }

    @Test
    fun typingIsNotDisturbedByLateSaves() {
        show()
        field("Model").performTextInputSelection(TextRange(0))
        field("Model").performTextInput("a")
        field("Model").performTextInput("b")
        // The first letter comes back from storage after the second was typed.
        state = state.copy(settings = state.settings.copy(model = "am1"))
        compose.waitForIdle()
        field("Model").performTextInput("c")

        assertEquals("abcm1", shown("Model"))
        assertEquals(listOf("setModel(am1)", "setModel(abm1)", "setModel(abcm1)"), calls)
    }

    @Test
    fun takesOverSettingsThatArriveLater() {
        show()
        state = state.copy(settings = state.settings.copy(endpoint = "https://b.test"))
        compose.waitForIdle()
        assertEquals("https://b.test", shown("Endpoint"))
    }

    @Test
    fun theKeyIsHiddenUntilAsked() {
        show()
        assertEquals("••••••", shown("API key"))
        compose.onNodeWithContentDescription("Show API key").performClick()
        assertEquals("secret", shown("API key"))
        compose.onNodeWithContentDescription("Hide API key").performClick()
        assertEquals("••••••", shown("API key"))
    }

    @Test
    fun removingTheKeyNeedsConfirmation() {
        show()
        field("API key").performClick()
        compose.onNodeWithText("Remove API key").performScrollTo().performClick()
        compose.onNodeWithText("Cancel").performClick()
        assertEquals(emptyList<String>(), calls)

        compose.onNodeWithText("Remove API key").performClick()
        compose.onNodeWithText("Remove").performClick()
        assertEquals(listOf("removeApiKey()"), calls)
        state = state.copy(settings = state.settings.copy(apiKey = ""), canFetchModels = false)
        compose.waitForIdle()
        assertEquals("", shown("API key"))
        compose.onNodeWithText("Remove API key").assertDoesNotExist()
        compose.onNodeWithText("Fetch models").assertIsNotEnabled()
    }

    @Test
    fun fetchingModelsOpensASearchableList() {
        show()
        compose.onNodeWithText("Fetch models").performScrollTo().performClick()
        assertEquals(listOf("fetchModels()"), calls)
        state = state.copy(models = ModelListState.Loading)
        compose.onNodeWithText("Fetching models…").assertExists()
        state = state.copy(models = ModelListState.Loaded(listOf("m1", "glm-5", "kimi-k3")))

        compose.onNodeWithText("Choose a model").assertIsDisplayed()
        field("Search models").performTextInput("nothing")
        compose.onNodeWithText("No model matches “nothing”.").assertIsDisplayed()
        compose.onNodeWithText("glm-5").assertDoesNotExist()
        compose.onNodeWithContentDescription("Back").performClick()

        compose.onNodeWithText("Choose from 3 models").performScrollTo().performClick()
        field("Search models").performTextInput("KIMI")
        compose.onNodeWithText("glm-5").assertDoesNotExist()
        compose.onNodeWithText("kimi-k3").performClick()
        assertEquals("setModel(kimi-k3)", calls.last())
        compose.onNodeWithText("AI provider").assertExists()
    }

    @Test
    fun aListNobodyAskedForDoesNotOpen() {
        show()
        state = state.copy(models = ModelListState.Loaded(listOf("m1")))
        compose.onNodeWithText("Choose from 1 model").assertExists()
        compose.onNodeWithText("Choose a model").assertDoesNotExist()
    }

    @Test
    fun showsWhyModelsCouldNotBeFetched() {
        show()
        state = state.copy(models = ModelListState.Failed("The key was refused."))
        compose.onNodeWithText("Could not fetch models. The key was refused.").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Fetch models").performScrollTo().performClick()
        assertEquals(listOf("fetchModels()"), calls)
    }

    @Test
    fun showsTheEventLog() {
        show()
        compose.onNodeWithText("Nothing has happened yet.", substring = true).assertExists()
        state = state.copy(events = listOf("14:03:12  Speech model ready"))
        compose.onNodeWithText("14:03:12  Speech model ready").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun showsLicencesAndGoesBackStepByStep() {
        show()
        compose.onNodeWithText("Open-source licences").performScrollTo().performClick()
        compose.onNodeWithText("Space Grotesk (OFL)").performClick()
        compose.waitUntil(10_000) {
            compose.onAllNodes(hasText("SIL OPEN FONT LICENSE", substring = true)).fetchSemanticsNodes().isNotEmpty()
        }
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.onNodeWithText("Space Grotesk (OFL)").assertIsDisplayed()
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.onNodeWithText("AI provider").assertExists()
        assertEquals(emptyList<String>(), calls)
    }

    @Test
    fun webSearchSaysWhatIsSentAndHasASwitchAndAKey() {
        show()
        compose.onNodeWithText("are based on what you say and are sent to Exa.", substring = true).performScrollTo()
        compose.onNodeWithText("Search the web").performScrollTo().assertIsOff().performClick()
        assertEquals(listOf("setWebSearch(true)"), calls)
        state = state.copy(settings = state.settings.copy(webSearch = true, exaApiKey = "exa"))
        compose.onNodeWithText("Search the web").assertIsOn()

        assertEquals("•••", shown("Exa API key"))
        field("Exa API key").performScrollTo().performTextReplacement("exa2")
        assertEquals("setExaApiKey(exa2)", calls.last())
        compose.onNodeWithText("Remove Exa API key").performScrollTo().performClick()
        compose.onNodeWithText("Remove").performClick()
        assertEquals("setExaApiKey()", calls.last())
    }

    @Test
    fun startsAtTheTopUnlessAskedForWebSearch() {
        show()
        compose.onNodeWithText("AI provider").assertIsDisplayed()
    }

    @Test
    fun canStartAtWebSearch() {
        state = state.copy(startAtWebSearch = true)
        show()
        compose.onNodeWithText("sent to Exa.", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Search the web").assertIsDisplayed()
        compose.onNodeWithText("AI provider").assertIsNotDisplayed()
        val top = compose.onNodeWithText("Web search").getUnclippedBoundsInRoot().top

        // The section stays put when the list of models arrives above it.
        state = state.copy(models = ModelListState.Loaded(listOf("m1")))
        assertEquals(top.value, compose.onNodeWithText("Web search").getUnclippedBoundsInRoot().top.value, 1f)
    }
}
