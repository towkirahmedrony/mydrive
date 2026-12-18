package com.mydrive.app.ui.album

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import androidx.core.content.FileProvider
import com.mydrive.app.MyDriveApp
import com.mydrive.app.data.media.FullImageLoader
import com.mydrive.app.data.model.MediaItem
import com.mydrive.app.data.model.MediaType
import com.mydrive.app.data.model.cacheVersion
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import kotlinx.coroutines.runBlocking

/**
 * Opens the Android share sheet for local selected media. Returns a user-facing
 * message when nothing can be shared, otherwise null.
 */
internal fun shareSelectedItems(context: Context, items: List<MediaItem>): String? {
    val uris = items.mapNotNull { item ->
        val value = item.uri
        if (value.startsWith("content://")) Uri.parse(value) else null
    }
    if (uris.isEmpty()) return "Nothing to share"
    val types = items.map { it.type }.distinct()
    val mime = when {
        types.size > 1 -> "*/*"
        types.single() == MediaType.VIDEO -> "video/*"
        else -> "image/*"
    }
    val intent = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
        type = mime
        putExtra(Intent.EXTRA_STREAM, ArrayList(uris))
        clipData = ClipData.newUri(context.contentResolver, "My Drive media", uris.first()).apply {
            uris.drop(1).forEach { addItem(ClipData.Item(it)) }
        }
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    val chooser = Intent.createChooser(intent, "Share").apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    return runCatching {
        context.startActivity(chooser)
        null
    }.getOrElse { "Unable to share selected items" }
}

internal suspend fun renderSelectionPdf(context: Context, items: List<MediaItem>): ByteArray? {
    val photos = items.filter { it.type == MediaType.PHOTO }
    if (photos.isEmpty()) return null
    val app = context.applicationContext as? MyDriveApp
    val document = PdfDocument()
    var pageNumber = 1
    var rendered = 0
    for (item in photos) {
        val bitmap = FullImageLoader.load(
            context = context,
            uriString = item.displayUri,
            maxDimPx = 2048,
            fallbackMediaId = item.remoteMediaId,
            previewUri = item.thumbnailUrl,
            sessionProvider = app?.sessionProvider,
            version = item.cacheVersion
        ) ?: continue
        if (bitmap.width <= 0 || bitmap.height <= 0) continue
        val pageInfo = PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNumber).create()
        val page = document.startPage(pageInfo)
        val canvas = page.canvas
        canvas.drawColor(android.graphics.Color.WHITE)
        val scale = minOf(
            PAGE_WIDTH.toFloat() / bitmap.width,
            PAGE_HEIGHT.toFloat() / bitmap.height
        )
        val drawWidth = bitmap.width * scale
        val drawHeight = bitmap.height * scale
        val left = (PAGE_WIDTH - drawWidth) / 2f
        val top = (PAGE_HEIGHT - drawHeight) / 2f
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        canvas.drawBitmap(
            bitmap,
            null,
            RectF(left, top, left + drawWidth, top + drawHeight),
            paint
        )
        document.finishPage(page)
        pageNumber++
        rendered++
    }
    if (rendered == 0) {
        document.close()
        return null
    }
    val output = ByteArrayOutputStream()
    document.writeTo(output)
    document.close()
    return output.toByteArray()
}

internal suspend fun createSelectionPdfFile(context: Context, items: List<MediaItem>): File? {
    val bytes = renderSelectionPdf(context, items) ?: return null
    val directory = File(context.cacheDir, "exports").apply { mkdirs() }
    val file = File(directory, "MyDrive-${System.currentTimeMillis()}.pdf")
    return runCatching {
        FileOutputStream(file).use { it.write(bytes) }
        file
    }.getOrNull()
}

internal fun sharePdfFile(context: Context, file: File): Boolean = runCatching {
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "application/pdf"
        putExtra(Intent.EXTRA_STREAM, uri)
        clipData = ClipData.newUri(context.contentResolver, "My Drive PDF", uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    val chooser = Intent.createChooser(intent, "Share PDF").apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    context.startActivity(chooser)
    true
}.getOrDefault(false)

internal class AlbumPrintAdapter(
    private val context: Context,
    private val items: List<MediaItem>
) : PrintDocumentAdapter() {
    override fun onLayout(
        oldAttributes: PrintAttributes?,
        newAttributes: PrintAttributes?,
        cancellationSignal: CancellationSignal?,
        callback: LayoutResultCallback?,
        extras: Bundle?
    ) {
        if (cancellationSignal?.isCanceled == true) {
            callback?.onLayoutCancelled()
            return
        }
        val info = PrintDocumentInfo.Builder("MyDrive-Photos.pdf")
            .setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT)
            .setPageCount(items.count { it.type == MediaType.PHOTO })
            .build()
        callback?.onLayoutFinished(info, true)
    }

    override fun onWrite(
        pages: Array<out PageRange>?,
        destination: ParcelFileDescriptor?,
        cancellationSignal: CancellationSignal?,
        callback: WriteResultCallback?,
        extras: Bundle?
    ) {
        val output = destination
        if (output == null) {
            callback?.onWriteFailed("Missing output file")
            return
        }
        Thread {
            try {
                val bytes = runBlocking { renderSelectionPdf(context, items) }
                if (bytes == null) {
                    callback?.onWriteFailed("No photos to print")
                    return@Thread
                }
                if (cancellationSignal?.isCanceled == true) {
                    callback?.onWriteCancelled()
                    return@Thread
                }
                FileOutputStream(output.fileDescriptor).use { stream ->
                    stream.write(bytes)
                }
                callback?.onWriteFinished(arrayOf(PageRange.ALL_PAGES))
            } catch (error: Exception) {
                callback?.onWriteFailed(error.message ?: "Print failed")
            } finally {
                runCatching { output.close() }
            }
        }.start()
    }
}

private const val PAGE_WIDTH = 595
private const val PAGE_HEIGHT = 842
