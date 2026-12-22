package com.stridewell.app.ui.main.recap

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import androidx.core.content.FileProvider
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Makes the share image for a recap. */
fun interface RecapImageSource {
    /** The image's content URI, or null when it could not be made. */
    suspend fun create(content: ShareCardContent, cycleId: String): String?
}

/** Draws recap images into the cache, where the share sheet reads them through a FileProvider. */
@Singleton
class RecapShareImages @Inject constructor(
    @param:ApplicationContext private val context: Context
) : RecapImageSource {

    private val directory = File(context.cacheDir, DIRECTORY)

    override suspend fun create(content: ShareCardContent, cycleId: String): String? = withContext(Dispatchers.Default) {
        try {
            val image = renderShareCard(context, content)
            withContext(Dispatchers.IO) {
                directory.mkdirs()
                val name = "recap-${cycleId.filter { it.isLetterOrDigit() || it == '-' || it == '_' }}"
                val partial = File(directory, "$name.tmp")
                val file = File(directory, "$name.png")
                partial.outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
                if (!partial.renameTo(file)) throw IOException("Could not save the share image")
                FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file).toString()
            }
        } catch (_: IOException) {
            null
        }
    }

    suspend fun clear() = withContext(Dispatchers.IO) {
        directory.deleteRecursively()
        Unit
    }

    private companion object {
        /** Listed in res/xml/file_paths.xml. */
        const val DIRECTORY = "shared_recaps"
    }
}

/** Opens the share sheet for an image. False when nothing can handle it. */
internal fun Context.shareImage(uri: String): Boolean {
    val image = Uri.parse(uri)
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "image/png"
        putExtra(Intent.EXTRA_STREAM, image)
        // The chooser passes read access on, and shows a preview, from the clip data.
        clipData = ClipData.newRawUri(null, image)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    return try {
        startActivity(Intent.createChooser(send, null))
        true
    } catch (_: ActivityNotFoundException) {
        false
    }
}
