package com.claha.grillme.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.claha.grillme.R
import com.claha.grillme.session.Question
import com.claha.grillme.session.Role
import com.claha.grillme.session.Session

private const val SUMMARY_KEY = "summary"
private const val END_KEY = "end"

/** The conversation so far, scrolled to whatever is newest. A finished one starts with its summary. */
@Composable
internal fun ConversationView(
    session: Session,
    showCleaned: Boolean,
    noMoreQuestions: Boolean,
    canFinish: Boolean,
    onFinish: () -> Unit,
) {
    val items = remember(session, showCleaned) { conversationItems(session, showCleaned) }
    if (items.isEmpty()) {
        Opening()
        return
    }

    val summary = session.messages.lastOrNull { it.role == Role.Summary }
    val atEnd = noMoreQuestions && summary == null
    val newest = when {
        summary != null -> SUMMARY_KEY
        atEnd -> END_KEY
        else -> items.last().key
    }
    val listState = rememberLazyListState()
    var shown by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(newest) {
        val target = if (summary != null) 0 else items.size - if (atEnd) 0 else 1
        // Jump when opening, glide when something is added, and stay put after a rotation.
        when (shown) {
            newest -> Unit
            null -> listState.scrollToItem(target)
            else -> listState.animateScrollToItem(target)
        }
        shown = newest
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        state = listState,
        contentPadding = PaddingValues(start = PageMargin, end = PageMargin, top = 8.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(28.dp),
    ) {
        if (summary != null) {
            item(key = SUMMARY_KEY) { Summary(summary.raw) }
            item(key = "conversation") {
                Column(verticalArrangement = Arrangement.spacedBy(24.dp)) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Text(
                        stringResource(R.string.conversation),
                        modifier = Modifier.semantics { heading() },
                        style = MaterialTheme.typography.headlineSmall,
                    )
                }
            }
        }
        items(items, key = { it.key }, contentType = { it::class }) { item ->
            Box(Modifier.animateItem()) {
                when (item) {
                    is ConversationItem.UserText -> UserBubble(item.text)
                    is ConversationItem.InterviewerText -> InterviewerText(item.text)
                    is ConversationItem.Answered -> AnsweredQuestion(item.question, item.answer)
                    is ConversationItem.OpenQuestion -> OpenQuestion(item.question, item.number, item.total)
                }
            }
        }
        if (atEnd) {
            item(key = END_KEY) { NoMoreQuestions(canFinish, onFinish, Modifier.animateItem()) }
        }
    }
}

@Composable
private fun Opening() {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = PageMargin, vertical = 24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(
            stringResource(R.string.opening_title),
            modifier = Modifier.semantics { heading() },
            style = MaterialTheme.typography.displaySmall,
        )
        Text(
            stringResource(R.string.opening_text),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyLarge,
        )
    }
}

@Composable
private fun UserBubble(text: String) {
    Box(Modifier.fillMaxWidth().padding(start = 40.dp), contentAlignment = Alignment.CenterEnd) {
        Surface(
            shape = MaterialTheme.shapes.large.copy(topEnd = CornerSize(6.dp)),
            color = MaterialTheme.colorScheme.surfaceContainer,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        ) {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                Speaker(stringResource(R.string.you))
                Text(text, style = MaterialTheme.typography.bodyLarge)
            }
        }
    }
}

@Composable
private fun InterviewerText(text: String) {
    Column(Modifier.fillMaxWidth().padding(end = 40.dp)) {
        Speaker(stringResource(R.string.interviewer))
        RichText(text)
    }
}

@Composable
private fun Speaker(name: String) = Text(
    name,
    color = MaterialTheme.colorScheme.onSurfaceVariant,
    style = MaterialTheme.typography.labelMedium,
)

@Composable
private fun AnsweredQuestion(question: Question, answer: String?) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(end = 40.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (question.title.isNotBlank()) {
                Text(question.title, style = MaterialTheme.typography.titleSmall)
            }
            if (question.body.isNotBlank()) {
                Text(question.body, style = MaterialTheme.typography.bodyLarge)
            }
            if (question.recommended.isNotBlank()) {
                Recommended(question.recommended, modifier = Modifier.padding(top = 8.dp))
            }
        }
        if (answer != null) {
            UserBubble(answer)
        } else {
            Text(
                stringResource(R.string.skipped),
                modifier = Modifier.align(Alignment.End),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

@Composable
private fun OpenQuestion(question: Question, number: Int, total: Int) {
    Column {
        Text(
            stringResource(R.string.question_progress, number, total),
            modifier = Modifier.semantics {
                heading()
                liveRegion = LiveRegionMode.Polite
            },
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.labelLarge,
        )
        RoundProgress(number, total, Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 20.dp))
        if (question.title.isNotBlank()) {
            Text(
                question.title,
                modifier = Modifier.padding(bottom = 4.dp),
                style = MaterialTheme.typography.titleMedium,
            )
        }
        if (question.body.isNotBlank()) {
            Text(question.body, style = MaterialTheme.typography.headlineMedium)
        }
        if (question.recommended.isNotBlank()) {
            Recommended(question.recommended, modifier = Modifier.padding(top = 20.dp), large = true)
        }
    }
}

/** One mark per question, filled up to the current one. The text above says the same. */
@Composable
private fun RoundProgress(number: Int, total: Int, modifier: Modifier = Modifier) {
    val done = MaterialTheme.colorScheme.primary
    val left = MaterialTheme.colorScheme.outlineVariant
    Canvas(modifier.height(3.dp)) {
        val gap = minOf(4.dp.toPx(), size.width / total / 3)
        val mark = (size.width - gap * (total - 1)) / total
        repeat(total) { index ->
            val start = index * (mark + gap)
            val x = if (layoutDirection == LayoutDirection.Rtl) size.width - start - mark else start
            drawRect(if (index < number) done else left, Offset(x, 0f), Size(mark, size.height))
        }
    }
}

/** The interviewer's suggestion, set apart by a rule instead of a colour. */
@Composable
private fun Recommended(text: String, modifier: Modifier = Modifier, large: Boolean = false) {
    val rule = MaterialTheme.colorScheme.outline
    Column(
        modifier = modifier
            .drawBehind {
                val width = 2.dp.toPx()
                val x = if (layoutDirection == LayoutDirection.Rtl) size.width - width else 0f
                drawRect(rule, Offset(x, 0f), Size(width, size.height))
            }
            .padding(start = 16.dp),
    ) {
        Text(
            stringResource(R.string.recommended),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = if (large) MaterialTheme.typography.labelLarge else MaterialTheme.typography.labelMedium,
        )
        Text(
            text,
            color = if (large) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
            style = if (large) MaterialTheme.typography.bodyLarge else MaterialTheme.typography.bodyMedium,
        )
    }
}

@Composable
private fun NoMoreQuestions(canFinish: Boolean, onFinish: () -> Unit, modifier: Modifier = Modifier) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            stringResource(R.string.no_more_title),
            modifier = Modifier.semantics {
                heading()
                liveRegion = LiveRegionMode.Polite
            },
            style = MaterialTheme.typography.headlineMedium,
        )
        Text(
            stringResource(R.string.no_more_text),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyLarge,
        )
        Button(
            onClick = onFinish,
            enabled = canFinish,
            modifier = Modifier.padding(top = 8.dp).heightIn(min = 48.dp),
        ) {
            Text(stringResource(R.string.finish))
        }
    }
}

@Composable
private fun Summary(text: String) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            stringResource(R.string.your_summary),
            modifier = Modifier.semantics {
                heading()
                liveRegion = LiveRegionMode.Polite
            },
            style = MaterialTheme.typography.displaySmall,
        )
        // The screen already has this title.
        RichText(text.trim().replaceFirst(Regex("""^[#*\s]*Summary[*\s]*:?[*\s]*""", RegexOption.IGNORE_CASE), ""))
    }
}
