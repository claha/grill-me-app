package com.claha.grillme.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp

internal sealed interface TextBlock {
    data class Heading(val text: String) : TextBlock
    data class Paragraph(val text: String) : TextBlock
    data class Item(val marker: String, val text: String, val nested: Boolean) : TextBlock
}

private val HeadingLine = Regex("""^#{1,6}\s+(.*?)\s*#*$""")
private val ItemLine = Regex("""^(\s*)([-*•]|\d+[.)])\s+(.*)$""")

/** The little Markdown that models use in summaries: headings, lists and emphasis. */
internal fun textBlocks(text: String): List<TextBlock> {
    val lines = text.lines().filter { it.isNotBlank() }
    return lines.mapIndexedNotNull { index, line ->
        val item = ItemLine.matchEntire(line)
        val heading = HeadingLine.matchEntire(line.trim())
        val plain = line.trim()
        when {
            plain.length >= 3 && plain.all { it == '-' } -> null
            heading != null -> TextBlock.Heading(heading.groupValues[1].asLabel())
            item != null -> {
                val (indent, marker, content) = item.destructured
                TextBlock.Item(if (marker[0].isDigit()) marker else "•", content, nested = indent.length >= 2)
            }
            // A short line on its own above a list is a label, with or without markup.
            plain.length <= 40 && !plain.endsWith('.') &&
                lines.getOrNull(index + 1)?.let(ItemLine::matches) == true -> TextBlock.Heading(plain.asLabel())
            else -> TextBlock.Paragraph(plain)
        }
    }
}

private fun String.asLabel() = replace("**", "").trim().removeSuffix(":")

private val Emphasis = Regex("""\*\*(.+?)\*\*|(?<!\w)\*(\S(?:.*?\S)?)\*(?!\w)|`(.+?)`""")

internal fun emphasised(text: String): AnnotatedString = buildAnnotatedString {
    var end = 0
    for (match in Emphasis.findAll(text)) {
        append(text, end, match.range.first)
        val (bold, italic, code) = match.destructured
        when {
            bold.isNotEmpty() -> withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(bold) }
            italic.isNotEmpty() -> withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { append(italic) }
            else -> append(code)
        }
        end = match.range.last + 1
    }
    append(text, end, text.length)
}

@Composable
internal fun RichText(text: String, modifier: Modifier = Modifier) {
    val blocks = remember(text) { textBlocks(text) }
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        blocks.forEach { block ->
            when (block) {
                is TextBlock.Heading -> Text(
                    block.text,
                    modifier = Modifier.padding(top = 16.dp).semantics { heading() },
                    style = MaterialTheme.typography.titleMedium,
                )
                is TextBlock.Paragraph -> Text(
                    emphasised(block.text),
                    style = MaterialTheme.typography.bodyLarge,
                )
                is TextBlock.Item -> Row(
                    modifier = Modifier
                        .padding(start = if (block.nested) 20.dp else 0.dp)
                        .semantics(mergeDescendants = true) {},
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        block.marker,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodyLarge,
                    )
                    Text(emphasised(block.text), style = MaterialTheme.typography.bodyLarge)
                }
            }
        }
    }
}
