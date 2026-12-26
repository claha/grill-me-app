package com.claha.grillme.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.claha.grillme.R
import com.claha.grillme.settings.Settings
import kotlin.math.roundToInt

private enum class SettingsPage { Main, Models, Licences }

@Composable
fun SettingsScreen(state: SettingsUiState, actions: SettingsActions) {
    var page by rememberSaveable { mutableStateOf(SettingsPage.Main) }
    val scroll = rememberScrollState()
    var webSearchTop by remember { mutableStateOf<Int?>(null) }
    // Where the page was scrolled to for the user. It follows the section, which moves when the list of
    // models arrives above it, until the user scrolls.
    var scrolledTo by rememberSaveable { mutableStateOf<Int?>(null) }
    LaunchedEffect(state.startAtWebSearch, webSearchTop) {
        val top = webSearchTop
        if (state.startAtWebSearch && top != null && (scrolledTo ?: scroll.value) == scroll.value) {
            scroll.scrollTo(top)
            scrolledTo = scroll.value
        }
    }
    if (page != SettingsPage.Main) {
        BackHandler { page = SettingsPage.Main }
    }
    when (page) {
        SettingsPage.Main -> MainSettings(
            state,
            actions,
            scroll,
            onOpen = { page = it },
            onWebSearchPlaced = { webSearchTop = it },
        )
        SettingsPage.Models -> ModelPicker(
            ids = (state.models as? ModelListState.Loaded)?.ids.orEmpty(),
            selected = state.settings.model,
            onSelect = {
                actions.setModel(it)
                page = SettingsPage.Main
            },
            onBack = { page = SettingsPage.Main },
        )
        SettingsPage.Licences -> LicencesPage(onBack = { page = SettingsPage.Main })
    }
}

@Composable
private fun MainSettings(
    state: SettingsUiState,
    actions: SettingsActions,
    scroll: ScrollState,
    onOpen: (SettingsPage) -> Unit,
    onWebSearchPlaced: (Int) -> Unit,
) {
    Page {
        TopBar(stringResource(R.string.settings), onBack = actions::back)
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(scroll)
                .padding(start = PageMargin, end = PageMargin, top = 8.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(32.dp),
        ) {
            Section(stringResource(R.string.provider)) {
                Text(
                    stringResource(R.string.provider_privacy),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyLarge,
                )
                SettingField(
                    value = state.settings.endpoint,
                    onValueChange = actions::setEndpoint,
                    label = stringResource(R.string.endpoint),
                    help = stringResource(R.string.endpoint_help),
                    keyboardType = KeyboardType.Uri,
                    imeAction = ImeAction.Next,
                )
                ApiKey(
                    apiKey = state.settings.apiKey,
                    onChange = actions::setApiKey,
                    onRemove = actions::removeApiKey,
                    label = stringResource(R.string.api_key),
                    help = stringResource(R.string.api_key_help),
                    show = stringResource(R.string.show_api_key),
                    hide = stringResource(R.string.hide_api_key),
                    remove = stringResource(R.string.remove_api_key),
                    removeTitle = stringResource(R.string.remove_api_key_title),
                    removeText = stringResource(R.string.remove_api_key_text),
                    imeAction = ImeAction.Next,
                )
                SettingField(
                    value = state.settings.model,
                    onValueChange = actions::setModel,
                    label = stringResource(R.string.model),
                    help = stringResource(R.string.model_help),
                    keyboardType = KeyboardType.Ascii,
                    imeAction = ImeAction.Done,
                )
                ModelList(state.canFetchModels, state.models, actions::fetchModels, onChoose = { onOpen(SettingsPage.Models) })
            }
            WebSearch(
                state.settings,
                actions,
                modifier = Modifier.onPlaced { onWebSearchPlaced(it.positionInParent().y.roundToInt()) },
            )
            Section(stringResource(R.string.event_log)) { EventLog(state.events) }
            LicencesRow(onClick = { onOpen(SettingsPage.Licences) })
        }
    }
}

@Composable
private fun Section(title: String, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(
            title,
            modifier = Modifier.semantics { heading() },
            style = MaterialTheme.typography.headlineSmall,
        )
        content()
    }
}

@Composable
private fun WebSearch(settings: Settings, actions: SettingsActions, modifier: Modifier = Modifier) {
    Section(stringResource(R.string.web_search), modifier) {
        Text(
            stringResource(R.string.web_search_privacy),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyLarge,
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .toggleable(settings.webSearch, role = Role.Switch, onValueChange = actions::setWebSearch)
                .heightIn(min = 56.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                stringResource(R.string.web_search_switch),
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.titleMedium,
            )
            Switch(checked = settings.webSearch, onCheckedChange = null)
        }
        ApiKey(
            apiKey = settings.exaApiKey,
            onChange = actions::setExaApiKey,
            onRemove = { actions.setExaApiKey("") },
            label = stringResource(R.string.exa_key),
            help = stringResource(R.string.exa_key_help),
            show = stringResource(R.string.show_exa_key),
            hide = stringResource(R.string.hide_exa_key),
            remove = stringResource(R.string.remove_exa_key),
            removeTitle = stringResource(R.string.remove_exa_key_title),
            removeText = stringResource(R.string.remove_exa_key_text),
            imeAction = ImeAction.Done,
        )
    }
}

@Composable
private fun ApiKey(
    apiKey: String,
    onChange: (String) -> Unit,
    onRemove: () -> Unit,
    label: String,
    help: String,
    show: String,
    hide: String,
    remove: String,
    removeTitle: String,
    removeText: String,
    imeAction: ImeAction,
) {
    val focus = LocalFocusManager.current
    var visible by remember { mutableStateOf(false) }
    var removing by rememberSaveable { mutableStateOf(false) }
    val toggleLabel = if (visible) hide else show
    val visibilityToggle = @Composable {
        TextButton(
            onClick = { visible = !visible },
            modifier = Modifier.padding(end = 4.dp).semantics { contentDescription = toggleLabel },
        ) {
            Text(stringResource(if (visible) R.string.hide else R.string.show))
        }
    }

    Column {
        SettingField(
            value = apiKey,
            onValueChange = onChange,
            label = label,
            help = help,
            // The password type also turns off suggestions and learning, even while the key is shown.
            keyboardType = KeyboardType.Password,
            imeAction = imeAction,
            visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
            trailing = visibilityToggle.takeIf { apiKey.isNotEmpty() },
        )
        if (apiKey.isNotBlank()) {
            OutlinedButton(
                onClick = { removing = true },
                modifier = Modifier.padding(top = 8.dp).heightIn(min = 48.dp),
            ) {
                Text(remove)
            }
        }
    }
    if (removing) {
        ConfirmDialog(
            title = removeTitle,
            text = removeText,
            confirm = stringResource(R.string.remove),
            onConfirm = {
                focus.clearFocus()
                visible = false
                onRemove()
            },
            onDismiss = { removing = false },
            destructive = true,
        )
    }
}

@Composable
private fun ModelList(canFetch: Boolean, models: ModelListState, onFetch: () -> Unit, onChoose: () -> Unit) {
    // Someone who just asked for the list wants to see it. This holds the state from before asking.
    var asked by remember { mutableStateOf<ModelListState?>(null) }
    LaunchedEffect(models, asked) {
        if (asked != null && asked !== models && models !is ModelListState.Loading) {
            asked = null
            if (models is ModelListState.Loaded && models.ids.isNotEmpty()) onChoose()
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        when (models) {
            ModelListState.NotLoaded -> Unit
            ModelListState.Loading ->
                StatusLine(stringResource(R.string.fetching_models), working = true, Modifier.heightIn(min = 48.dp))
            is ModelListState.Failed -> Message(stringResource(R.string.fetch_failed, models.message))
            is ModelListState.Loaded -> if (models.ids.isEmpty()) {
                Message(stringResource(R.string.fetch_empty))
            } else {
                Button(onClick = onChoose, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(pluralStringResource(R.plurals.choose_from_models, models.ids.size, models.ids.size))
                }
            }
        }
        if (models !is ModelListState.Loading) {
            OutlinedButton(
                onClick = {
                    asked = models
                    onFetch()
                },
                enabled = canFetch,
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text(stringResource(R.string.fetch_models))
            }
        }
    }
}

@Composable
private fun Message(text: String) = Text(
    text,
    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
    style = MaterialTheme.typography.bodyMedium,
)

@Composable
private fun EventLog(events: List<String>) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (events.isEmpty()) {
                Text(stringResource(R.string.event_log_empty), style = MaterialTheme.typography.bodyMedium)
            }
            // Newest first, so nobody has to scroll for what just happened.
            events.takeLast(30).asReversed().forEach {
                Text(it, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
private fun LicencesRow(onClick: () -> Unit) {
    Column {
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Row(
            modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 56.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                stringResource(R.string.licences),
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.titleMedium,
            )
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    }
}
