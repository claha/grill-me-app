package com.claha.grillme.session

import android.app.Activity
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.core.content.FileProvider
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * An intent must stay well below Android's 1 MB limit, which is shared with other traffic.
 * Text takes two bytes per character, and the chooser adds a second copy.
 */
internal const val MAX_SHARED_TEXT = 100_000

/** Opens the share sheet with the interview as Markdown: as text, or as a file when it is very long. */
fun shareMarkdown(context: Context, session: Session) {
    // Sharing can fail in ways that depend on the phone and the other app. None of them should end the interview.
    try {
        context.startActivity(shareIntent(context, session))
    } catch (_: Exception) {
        Toast.makeText(context, "Could not share this interview.", Toast.LENGTH_LONG).show()
    }
}

private fun shareIntent(context: Context, session: Session): Intent {
    val title = session.title.ifBlank { UNTITLED }
    val markdown = session.toMarkdown()
    val send = Intent(Intent.ACTION_SEND)
        .setType("text/plain")
        .putExtra(Intent.EXTRA_SUBJECT, title)
        .putExtra(Intent.EXTRA_TITLE, title)
    if (markdown.length <= MAX_SHARED_TEXT) {
        send.putExtra(Intent.EXTRA_TEXT, markdown)
    } else {
        val uri = writeSharedFile(context, session, markdown)
        send.putExtra(Intent.EXTRA_STREAM, uri)
        // The chooser and the chosen app get read access through the clip data.
        send.clipData = ClipData.newRawUri(title, uri)
        send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    return Intent.createChooser(send, "Share interview").apply {
        if (context !is Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}

private fun writeSharedFile(context: Context, session: Session, markdown: String): Uri {
    val directory = File(context.cacheDir, "shared").apply { mkdirs() }
    // Keep recent files, since the receiving app may not have read them yet.
    val yesterday = System.currentTimeMillis() - TimeUnit.DAYS.toMillis(1)
    directory.listFiles().orEmpty().filter { it.lastModified() < yesterday }.forEach { it.delete() }

    val date = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(session.createdAt))
    val suffix = session.id.filter { it.isLetterOrDigit() }.take(8)
    val file = File(directory, "interview-$date-$suffix.md")
    file.writeText(markdown)
    return FileProvider.getUriForFile(context, "${context.packageName}.share", file)
}
