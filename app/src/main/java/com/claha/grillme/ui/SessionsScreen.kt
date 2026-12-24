package com.claha.grillme.ui

import android.text.format.DateUtils
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.claha.grillme.R
import com.claha.grillme.session.SessionSummary

@Composable
fun SessionsScreen(state: SessionsUiState, actions: SessionsActions) {
    var deleting by rememberSaveable { mutableStateOf<String?>(null) }

    Page {
        TopBar(stringResource(R.string.saved_interviews), onBack = actions::back)
        when {
            state.sessions.isNotEmpty() -> LazyColumn(
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(bottom = 24.dp),
            ) {
                items(state.sessions, key = { it.id }) { session ->
                    Column(Modifier.animateItem()) {
                        SessionRow(
                            session = session,
                            onOpen = { actions.openSession(session.id) },
                            onShare = { actions.shareSession(session.id) },
                            onDelete = { deleting = session.id },
                        )
                        HorizontalDivider(
                            modifier = Modifier.padding(horizontal = PageMargin),
                            color = MaterialTheme.colorScheme.outlineVariant,
                        )
                    }
                }
            }
            state.loading -> StatusLine(
                stringResource(R.string.loading_sessions),
                working = true,
                modifier = Modifier.fillMaxWidth().padding(PageMargin),
            )
            else -> NoSessions()
        }
    }

    state.sessions.firstOrNull { it.id == deleting }?.let { session ->
        ConfirmDialog(
            title = stringResource(R.string.delete_title),
            text = stringResource(R.string.delete_text, session.displayTitle()),
            confirm = stringResource(R.string.delete),
            onConfirm = { actions.deleteSession(session.id) },
            onDismiss = { deleting = null },
            destructive = true,
        )
    }
}

@Composable
internal fun SessionSummary.displayTitle(): String = title.ifBlank { stringResource(R.string.untitled_interview) }

@Composable
private fun SessionRow(session: SessionSummary, onOpen: () -> Unit, onShare: () -> Unit, onDelete: () -> Unit) {
    val title = session.displayTitle()
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClickLabel = stringResource(R.string.open_interview), onClick = onOpen)
            // The icons at the end have 12 dp of their own space.
            .padding(start = PageMargin, end = 12.dp, top = 16.dp, bottom = 4.dp),
    ) {
        Text(
            title,
            modifier = Modifier.padding(end = 12.dp),
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.titleMedium,
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    stringResource(
                        R.string.session_details,
                        stringResource(if (session.finished) R.string.interview_finished else R.string.interview_in_progress),
                        pluralStringResource(R.plurals.message_count, session.messageCount, session.messageCount),
                    ),
                    style = MaterialTheme.typography.bodySmall,
                )
                Text(
                    updated(session.updatedAt),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            BarButton(Icons.Default.Share, stringResource(R.string.share_named, title), onShare)
            BarButton(Icons.Default.Delete, stringResource(R.string.delete_named, title), onDelete)
        }
    }
}

private fun updated(at: Long): String {
    val now = System.currentTimeMillis()
    return DateUtils.getRelativeTimeSpanString(minOf(at, now), now, DateUtils.MINUTE_IN_MILLIS).toString()
}

@Composable
private fun NoSessions() {
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(PageMargin),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(
            stringResource(R.string.no_sessions_title),
            modifier = Modifier.semantics { heading() },
            style = MaterialTheme.typography.displaySmall,
        )
        Text(
            stringResource(R.string.no_sessions_text),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyLarge,
        )
    }
}
