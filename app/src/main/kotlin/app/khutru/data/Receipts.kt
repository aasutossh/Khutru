package app.khutru.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.net.Uri
import android.os.Build
import app.khutru.data.db.AttachmentEntity
import app.khutru.data.db.KhutruDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File

/** A receipt image ready to store: WebP bytes and its size. */
class ReceiptImage(val bytes: ByteArray, val width: Int, val height: Int)

object ReceiptCompressor {
    const val LONGEST_SIDE = 800
    const val MIN_SHORT_SIDE = 480
    const val MAX_LONG_SIDE = 1600
    const val TARGET_BYTES = 30 * 1024
    /** Same as the Storage bucket's limit. */
    const val MAX_FILE_BYTES = 80 * 1024

    /** True when [bytes] is an image within the size this app writes (checked from the header, without decoding). */
    fun fitsLimits(bytes: ByteArray): Boolean {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o)
        return o.outWidth in 1..MAX_LONG_SIDE && o.outHeight in 1..MAX_LONG_SIDE
    }

    /** Decodes a stored receipt for display, refusing files that are too big or larger than this app writes. */
    fun load(file: File): Bitmap? {
        if (!file.isFile || file.length() > MAX_FILE_BYTES) return null
        val bytes = file.readBytes()
        if (!fitsLimits(bytes)) return null
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
    }

    /**
     * Grayscale, longest side [LONGEST_SIDE] px, WebP starting at quality 40 and lowered step by step until it fits
     * [TARGET_BYTES]. A cropped receipt usually lands at 15–30 KB, small enough to sync on the free tier.
     */
    fun compress(context: Context, uri: Uri): ReceiptImage? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        // A bounds-only decode returns null by design: read the size from the options, not the result.
        (context.contentResolver.openInputStream(uri) ?: return null).use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= LONGEST_SIDE &&
            minOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= MIN_SHORT_SIDE) sample *= 2
        val src = context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
        } ?: return null
        return compress(src)
    }

    fun compress(src: Bitmap): ReceiptImage {
        // Longest side 800 px, but a long thin receipt keeps its short side at 480 px (up to 1600 px long) so the
        // text stays readable.
        val long = maxOf(src.width, src.height).toFloat(); val short = minOf(src.width, src.height).toFloat()
        val scale = minOf(1f, maxOf(LONGEST_SIDE / long, minOf(MIN_SHORT_SIDE / short, MAX_LONG_SIDE / long)))
        val w = (src.width * scale).toInt().coerceAtLeast(1); val h = (src.height * scale).toInt().coerceAtLeast(1)
        val gray = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        Canvas(gray).drawBitmap(Bitmap.createScaledBitmap(src, w, h, true), 0f, 0f,
            Paint(Paint.FILTER_BITMAP_FLAG).apply { colorFilter = ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(0f) }) })
        @Suppress("DEPRECATION")
        val format = if (Build.VERSION.SDK_INT >= 30) Bitmap.CompressFormat.WEBP_LOSSY else Bitmap.CompressFormat.WEBP
        var quality = 40
        var out: ByteArray
        do {
            out = ByteArrayOutputStream().use { gray.compress(format, quality, it); it.toByteArray() }
            quality -= 6
        } while (out.size > TARGET_BYTES && quality >= 10)
        return ReceiptImage(out, w, h)
    }
}

/** Receipt photos for entries. Files live in the app's private storage; sync uploads them to the receipts bucket. */
class ReceiptRepository(private val context: Context, private val db: KhutruDatabase, private val session: Session) {
    private val dir get() = File(context.filesDir, "receipts").apply { mkdirs() }

    /** Where a receipt's image is on this phone (whether or not it has been downloaded yet). */
    fun fileFor(a: AttachmentEntity): File = File(dir, a.id + ".webp")

    fun observeFor(txnId: String): Flow<List<AttachmentEntity>> = db.attachments().observeFor(txnId)

    suspend fun attach(txnId: String, image: ReceiptImage): AttachmentEntity = withContext(Dispatchers.IO) {
        val user = session.userId(); val t = now()
        val a = AttachmentEntity(newId(), txnId, null, null, image.bytes.size.toLong(), image.width, image.height, t, t, user, user)
        fileFor(a).writeBytes(image.bytes)
        val row = a.copy(localPath = fileFor(a).absolutePath)
        db.attachments().upsert(row)
        row
    }

    suspend fun remove(a: AttachmentEntity) = withContext(Dispatchers.IO) {
        db.attachments().upsert(a.copy(deleted = true, updatedAt = now(), updatedBy = session.userId(), dirty = true))
        fileFor(a).delete()
    }
}
