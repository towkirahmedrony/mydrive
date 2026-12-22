package com.mydrive.app.data.vault

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.mydrive.app.data.local.VaultItemEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Decrypts Private Vault media into pixels for the vault's own gallery grid and
 * its viewer.
 *
 * The ciphertext is the only copy of a hidden file, so a thumbnail or a full
 * frame can only be produced by decrypting it. Each decrypt writes to a private,
 * transient file under `cacheDir/vault_previews` (never a shared directory),
 * which is deleted as soon as the bitmap is decoded — or, for a video that is
 * being played, when the viewer closes or the vault locks.
 */
class VaultMediaPreviewLoader(private val crypto: VaultCrypto) {

    /** Decrypts an image and returns a grid-sized bitmap, or null when unreadable. */
    suspend fun loadThumbnail(
        item: VaultItemEntity,
        targetPx: Int = THUMBNAIL_PX
    ): Bitmap? = withContext(Dispatchers.IO) {
        if (!isImage(item)) return@withContext null
        val file = crypto.previewFile(item.vaultItemId, TMP_THUMB)
        try {
            if (!decrypt(item, file)) return@withContext null
            decodeSampled(file, targetPx)
        } finally {
            runCatching { file.delete() }
        }
    }

    /** Decrypts an image and returns a bitmap sized for the viewer. */
    suspend fun loadFullImage(
        item: VaultItemEntity,
        targetPx: Int = FULL_TARGET_PX
    ): Bitmap? = withContext(Dispatchers.IO) {
        if (!isImage(item)) return@withContext null
        val file = crypto.previewFile(item.vaultItemId, TMP_VIEW)
        try {
            if (!decrypt(item, file)) return@withContext null
            decodeSampled(file, targetPx)
        } finally {
            runCatching { file.delete() }
        }
    }

    /**
     * Decrypts a video to its transient preview file and returns it for playback.
     * The caller must call [discardViewFile] when playback ends or the vault locks.
     */
    suspend fun prepareVideo(item: VaultItemEntity): File? = withContext(Dispatchers.IO) {
        val file = crypto.previewFile(item.vaultItemId, TMP_VIEW)
        if (decrypt(item, file)) file else null
    }

    /** Deletes the transient decrypted file left by [loadFullImage] / [prepareVideo]. */
    fun discardViewFile(vaultItemId: String) {
        runCatching { crypto.previewFile(vaultItemId, TMP_VIEW).delete() }
    }

    private fun decrypt(item: VaultItemEntity, destination: File): Boolean {
        val result = runCatching { crypto.decryptFromVault(item.vaultItemId, destination) }.getOrNull()
        if (result is VaultCrypto.VaultWriteResult.Success) return true
        runCatching { destination.delete() }
        return false
    }

    private fun decodeSampled(file: File, targetPx: Int): Bitmap? {
        if (!file.isFile || file.length() <= 0L) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val options = BitmapFactory.Options().apply {
            inSampleSize = sampleSize(bounds.outWidth, bounds.outHeight, targetPx)
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        return BitmapFactory.decodeFile(file.absolutePath, options)
    }

    private fun sampleSize(width: Int, height: Int, targetPx: Int): Int {
        var sample = 1
        var longest = maxOf(width, height)
        while (longest / 2 >= targetPx) {
            sample *= 2
            longest /= 2
        }
        return sample
    }

    companion object {
        const val THUMBNAIL_PX = 288
        const val FULL_TARGET_PX = 2048
        private const val TMP_THUMB = "thumb"
        private const val TMP_VIEW = "view"

        fun isVideo(item: VaultItemEntity): Boolean =
            item.originalMimeType.startsWith("video/", ignoreCase = true)

        fun isImage(item: VaultItemEntity): Boolean =
            !isVideo(item)
    }
}
