package com.claha.grillme.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Build
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.core.graphics.createBitmap
import java.io.File

/** Saves what is on screen to app/build/screenshots, for looking at rather than comparing. */
fun AndroidComposeTestRule<*, out ComponentActivity>.screenshot(name: String) {
    waitForIdle()
    runOnUiThread {
        val view = activity.window.decorView
        val bitmap = createBitmap(view.width, view.height)
        view.draw(Canvas(bitmap))
        val file = File("build/screenshots/$name-api${Build.VERSION.SDK_INT}.png")
        file.parentFile!!.mkdirs()
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
