package ani.dantotsu.download.manga

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import ani.dantotsu.media.manga.ImageData
import ani.dantotsu.util.Logger
import ani.dantotsu.util.createDataSaver
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Fetches a manga page for saving to disk at full resolution. The reader decodes through a
 * memory-capped, subsampling decoder, which made downloaded chapters blurry, so downloads use
 * their own path. A non-image response (an error page served with 200) returns null so the
 * caller retries instead of saving it as a page.
 */
suspend fun ImageData.fetchFullSizePage(): Bitmap? = withContext(Dispatchers.IO) {
    try {
        val originalUrl = page.imageUrl ?: ""
        val compressedUrl = createDataSaver().compress(originalUrl)
        var bytes: ByteArray? = null

        if (compressedUrl != originalUrl) {
            try {
                page.imageUrl = compressedUrl
                source.getImage(page).use { if (it.isSuccessful) bytes = it.body.bytes() }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Logger.log("DataSaver failed, falling back to original: ${e.message}")
            } finally {
                page.imageUrl = originalUrl
            }
        }
        if (bytes == null) {
            source.getImage(page).use { if (it.isSuccessful) bytes = it.body.bytes() }
        }

        val data = bytes ?: return@withContext null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(data, 0, data.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@withContext null
        // RGB_565 halves memory, as upstream did.
        BitmapFactory.decodeByteArray(data, 0, data.size, BitmapFactory.Options().apply {
            inPreferredConfig = Bitmap.Config.RGB_565
        })
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Logger.log("Manga page fetch error: ${e.message}")
        null
    } catch (_: OutOfMemoryError) {
        null
    }
}
