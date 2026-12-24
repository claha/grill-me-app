package com.claha.grillme.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.os.Build
import android.view.inspector.WindowInspector
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.core.graphics.createBitmap
import java.io.File

/** Saves what is on screen to app/build/screenshots, for looking at rather than comparing. */
fun AndroidComposeTestRule<*, out ComponentActivity>.screenshot(name: String) {
    waitForIdle()
    runOnUiThread {
        val main = activity.window.decorView
        val bitmap = createBitmap(main.width, main.height)
        val canvas = Canvas(bitmap)
        main.draw(canvas)
        if (Build.VERSION.SDK_INT >= 29) {
            // Dialogs have a window of their own, which is centred.
            WindowInspector.getGlobalWindowViews().filter { it !== main && it.isShown }.forEach { dialog ->
                canvas.drawColor(Color.argb(100, 0, 0, 0))
                canvas.save()
                canvas.translate((main.width - dialog.width) / 2f, (main.height - dialog.height) / 2f)
                dialog.draw(canvas)
                canvas.restore()
            }
        }
        val file = File("build/screenshots/$name-api${Build.VERSION.SDK_INT}.png")
        file.parentFile!!.mkdirs()
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
