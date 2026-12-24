package com.claha.grillme.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.claha.grillme.R

@Composable
internal fun ModelPicker(ids: List<String>, selected: String, onSelect: (String) -> Unit, onBack: () -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    val matches = remember(ids, query) { ids.filter { it.contains(query.trim(), ignoreCase = true) } }

    Page {
        TopBar(stringResource(R.string.choose_model), onBack = onBack)
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            modifier = Modifier.fillMaxWidth().padding(horizontal = PageMargin, vertical = 8.dp),
            label = { Text(stringResource(R.string.search_models)) },
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
            singleLine = true,
            shape = MaterialTheme.shapes.small,
            keyboardOptions = KeyboardOptions(
                autoCorrectEnabled = false,
                keyboardType = KeyboardType.Ascii,
                imeAction = ImeAction.Search,
            ),
        )
        LazyColumn(modifier = Modifier.weight(1f)) {
            if (matches.isEmpty()) {
                item {
                    Text(
                        stringResource(R.string.no_matching_models, query.trim()),
                        modifier = Modifier.padding(horizontal = PageMargin, vertical = 16.dp),
                        style = MaterialTheme.typography.bodyLarge,
                    )
                }
            }
            items(matches) { id ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .selectable(selected = id == selected, role = Role.RadioButton) { onSelect(id) }
                        .heightIn(min = 56.dp)
                        .padding(horizontal = PageMargin, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(id, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                    if (id == selected) Icon(Icons.Default.Check, contentDescription = null)
                }
                HorizontalDivider(
                    modifier = Modifier.padding(horizontal = PageMargin),
                    color = MaterialTheme.colorScheme.outlineVariant,
                )
            }
        }
    }
}
