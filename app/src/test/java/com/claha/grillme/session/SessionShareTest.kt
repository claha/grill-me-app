package com.claha.grillme.session

import android.app.Activity
import android.app.Application
import android.content.ActivityNotFoundException
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.ProviderInfo
import android.net.Uri
import android.os.Bundle
import androidx.core.content.FileProvider
import com.claha.grillme.R
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowToast

@Suppress("DEPRECATION")
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [24, 35])
class SessionShareTest {
    private val app: Application = RuntimeEnvironment.getApplication()

    private fun session(text: String) = Session("abc-123", 1, 2, listOf(Message(Role.User, text, text, 1)))

    private fun startedChooser(): Intent {
        val chooser = shadowOf(app).nextStartedActivity
        assertEquals(Intent.ACTION_CHOOSER, chooser.action)
        return chooser
    }

    private fun Intent.target() = getParcelableExtra<Intent>(Intent.EXTRA_INTENT)!!

    @Test
    fun sharesTitleAndText() {
        shareMarkdown(app, session("Fix the garage"))
        val chooser = startedChooser()
        assertTrue(chooser.flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0)
        assertEquals("Share interview", chooser.getStringExtra(Intent.EXTRA_TITLE))

        val send = chooser.target()
        assertEquals(Intent.ACTION_SEND, send.action)
        assertEquals("text/plain", send.type)
        assertEquals("Fix the garage", send.getStringExtra(Intent.EXTRA_SUBJECT))
        assertEquals(session("Fix the garage").toMarkdown(), send.getStringExtra(Intent.EXTRA_TEXT))
        assertNull(send.getParcelableExtra<Uri>(Intent.EXTRA_STREAM))
    }

    @Test
    fun staysInTheTaskOfAnActivity() {
        shareMarkdown(Robolectric.buildActivity(Activity::class.java).setup().get(), session("Hi"))
        assertEquals(0, startedChooser().flags and Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    @Test
    fun sharesAVeryLongInterviewAsAFile() {
        registerFileProvider()
        val old = File(app.cacheDir, "shared/old.md").apply {
            parentFile!!.mkdirs()
            writeText("old")
            setLastModified(1)
        }
        val long = session("word ".repeat(MAX_SHARED_TEXT))
        shareMarkdown(app, long)

        val send = startedChooser().target()
        assertNull(send.getStringExtra(Intent.EXTRA_TEXT))
        assertTrue(send.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
        val uri = send.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)!!
        assertEquals("content", uri.scheme)
        assertEquals("com.claha.grillme.share", uri.authority)
        assertEquals(uri, send.clipData!!.getItemAt(0).uri)

        val file = File(app.cacheDir, uri.path!!.removePrefix("/"))
        assertTrue(file.name, Regex("""interview-\d{4}-\d\d-\d\d-abc123\.md""").matches(file.name))
        assertEquals(long.toMarkdown(), file.readText())
        assertFalse(old.exists())
    }

    @Test
    fun tellsTheUserWhenNothingCanShare() {
        val context = object : ContextWrapper(app) {
            override fun startActivity(intent: Intent) = throw ActivityNotFoundException()
        }
        shareMarkdown(context, session("Hi"))
        assertNull(shadowOf(app).nextStartedActivity)
        assertNotNull(ShadowToast.getLatestToast())
    }

    /** Does what the manifest entry does in the app. */
    private fun registerFileProvider() {
        val info = ProviderInfo().apply {
            name = FileProvider::class.java.name
            packageName = app.packageName
            authority = "${app.packageName}.share"
            applicationInfo = app.applicationInfo
            grantUriPermissions = true
            metaData = Bundle().apply { putInt("android.support.FILE_PROVIDER_PATHS", R.xml.share_paths) }
        }
        shadowOf(app.packageManager).addOrUpdateProvider(info)
    }
}
