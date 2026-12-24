package com.claha.grillme.ui

import android.content.res.AssetManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.claha.grillme.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val FOLDER = "licenses"

/** Lists the files in assets/licenses, so adding a file there is all it takes to show it. */
@Composable
internal fun LicencesPage(onBack: () -> Unit) {
    val assets = LocalContext.current.assets
    var opened by rememberSaveable { mutableStateOf<String?>(null) }
    val file = opened
    if (file != null) {
        BackHandler { opened = null }
        LicenceText(assets, file, onBack = { opened = null })
        return
    }

    val files = remember(assets) { assets.list(FOLDER).orEmpty().sortedBy { it.title() } }
    Page {
        TopBar(stringResource(R.string.licences), onBack = onBack)
        LazyColumn(modifier = Modifier.weight(1f)) {
            item {
                Text(
                    stringResource(R.string.licences_text),
                    modifier = Modifier.padding(start = PageMargin, end = PageMargin, top = 8.dp, bottom = 16.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyLarge,
                )
            }
            items(files) { name ->
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { opened = name }
                        .heightIn(min = 56.dp)
                        .padding(horizontal = PageMargin, vertical = 8.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    Text(name.title(), style = MaterialTheme.typography.titleMedium)
                }
                HorizontalDivider(
                    modifier = Modifier.padding(horizontal = PageMargin),
                    color = MaterialTheme.colorScheme.outlineVariant,
                )
            }
        }
    }
}

@Composable
private fun LicenceText(assets: AssetManager, file: String, onBack: () -> Unit) {
    val text by produceState("", file) {
        value = withContext(Dispatchers.IO) {
            assets.open("$FOLDER/$file").bufferedReader().use { it.readText() }
        }
    }
    Page {
        TopBar(file.title(), onBack = onBack)
        Text(
            text,
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(start = PageMargin, end = PageMargin, top = 8.dp, bottom = 32.dp),
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

/** "OFL-SpaceGrotesk.txt" becomes "Space Grotesk (OFL)". */
private fun String.title(): String {
    val name = removeSuffix(".txt").removeSuffix(".md")
    val project = name.substringAfter('-').replace(Regex("(?<=[a-z])(?=[A-Z])"), " ")
    val licence = name.substringBefore('-', "")
    return if (licence.isEmpty()) name else "$project ($licence)"
}
