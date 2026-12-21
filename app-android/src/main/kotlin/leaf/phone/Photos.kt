package leaf.phone

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import androidx.core.content.FileProvider
import java.io.File

/** Photos of paper taken with the camera for Scan paper, kept in Leaf's cache until they become pages. */
object Photos {
    private const val AUTHORITY = "dev.leaf.app.photos"

    /** A new empty photo file and the address the camera app writes it through. */
    fun newPhoto(context: Context): Pair<File, Uri> {
        val dir = File(context.cacheDir, "photos").apply { mkdirs() }
        val f = File(dir, "page-${System.currentTimeMillis()}.jpg")
        return f to FileProvider.getUriForFile(context, AUTHORITY, f)
    }

    /**
     * Cameras often save the picture sideways with a note saying how to turn it. Leaf turns the pixels themselves, so the page comes out
     * upright in every PDF reader. A photo without the note is left as it is. Returns false when the file is not a picture.
     */
    fun upright(f: File): Boolean {
        val turn = runCatching {
            when (ExifInterface(f.path).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90; ExifInterface.ORIENTATION_ROTATE_180 -> 180; ExifInterface.ORIENTATION_ROTATE_270 -> 270; else -> 0
            }
        }.getOrDefault(0)
        if (turn == 0) return f.length() > 0
        val b = BitmapFactory.decodeFile(f.path) ?: return false
        val turned = Bitmap.createBitmap(b, 0, 0, b.width, b.height, Matrix().apply { postRotate(turn.toFloat()) }, true)
        f.outputStream().use { turned.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        b.recycle(); turned.recycle()
        return true
    }
}
