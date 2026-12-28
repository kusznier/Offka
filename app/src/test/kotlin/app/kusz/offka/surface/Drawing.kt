package app.kusz.offka.surface

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas

/** What the activity shows. Real only with Robolectric's native graphics. */
internal fun Activity.draw(): Bitmap {
    val view = window.decorView
    return Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888).also { view.draw(Canvas(it)) }
}

/** How many pixels have [color]. */
internal fun Bitmap.count(color: Int): Int {
    val pixels = IntArray(width * height).also { getPixels(it, 0, width, 0, 0, width, height) }
    return pixels.count { it == color }
}
