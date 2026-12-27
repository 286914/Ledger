package com.example.ledger.data

import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import android.graphics.BitmapFactory
import android.net.Uri
import java.io.File
import java.io.FileOutputStream
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * 统一图片压缩与降采样解码：手机拍照原图动辄 3~5MB、4000x3000，
 * 直接保存全尺寸 JPEG 85 会让「用户数据和缓存」迅速涨到十几兆，
 * 列表全尺寸解码还容易造成卡顿与 OOM。
 */
object ImageStorage {
    /** 持久化图片最大边长：1600px 足够看清小票与物品细节 */
    private const val MAX_SAVE_SIDE = 1600
    /** 识图/预览解码最大边长 */
    private const val MAX_DECODE_SIDE = 1600
    /** 列表缩略图最大边长 */
    private const val THUMB_SIDE = 720
    private const val JPEG_QUALITY = 78

    private fun sampleSize(srcW: Int, srcH: Int, maxSide: Int): Int {
        val longest = max(srcW, srcH)
        if (longest <= maxSide) return 1
        var s = 1
        while (longest / s > maxSide * 1.5) s *= 2
        return max(1, s)
    }

    private fun scaleToMax(bitmap: Bitmap, maxSide: Int): Bitmap {
        val w = bitmap.width
        val h = bitmap.height
        val longest = max(w, h)
        if (longest <= maxSide) return bitmap
        val ratio = maxSide.toFloat() / longest
        return Bitmap.createScaledBitmap(
            bitmap,
            max(1, (w * ratio).roundToInt()),
            max(1, (h * ratio).roundToInt()),
            true
        )
    }

    /** 从 Uri 降采样解码，避免一次性把 4000x3000 原图加载进内存 */
    fun decodeUri(context: Context, uri: Uri, maxSide: Int = MAX_DECODE_SIDE): Bitmap? =
        runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            // 注意：inJustDecodeBounds 时 decodeStream 必返回 null，不能拿它判断流是否打开
            context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, bounds)
            }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            val options = BitmapFactory.Options().apply {
                inSampleSize = sampleSize(bounds.outWidth, bounds.outHeight, maxSide)
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            val decoded = context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, options)
            } ?: return null
            val scaled = scaleToMax(decoded, maxSide)
            if (scaled !== decoded) decoded.recycle()
            scaled
        }.onFailure { Log.w("ImageStorage", "decodeUri failed", it) }.getOrNull()

    /** 按 inSampleSize 加载缩略图，供列表/详情小图展示 */
    fun loadThumbnail(path: String, maxSide: Int = THUMB_SIDE): Bitmap? =
        runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(path, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            val options = BitmapFactory.Options().apply {
                inSampleSize = sampleSize(bounds.outWidth, bounds.outHeight, maxSide)
            }
            BitmapFactory.decodeFile(path, options)
        }.getOrNull()

    /** 压缩保存已有 Bitmap（不回收调用方传入的 Bitmap） */
    fun saveBitmap(bitmap: Bitmap, dir: File, prefix: String): File? = runCatching {
        dir.mkdirs()
        val file = File(dir, "$prefix-${System.currentTimeMillis()}-${(Math.random() * 100000).toInt()}.jpg")
        val scaled = scaleToMax(bitmap, MAX_SAVE_SIDE)
        FileOutputStream(file).use { out ->
            scaled.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out)
        }
        if (scaled !== bitmap) scaled.recycle()
        Log.d("ImageStorage", "saved ${file.name} ${scaled.width}x${scaled.height} ${file.length()}B")
        file
    }.onFailure { Log.w("ImageStorage", "saveBitmap failed", it) }.getOrNull()

    /** 从 Uri 降采样解码并压缩保存为 JPEG，失败返回 null */
    fun saveFromUri(context: Context, uri: Uri, dir: File, prefix: String): File? =
        decodeUri(context, uri, MAX_SAVE_SIDE)?.let { bitmap ->
            val file = saveBitmap(bitmap, dir, prefix)
            bitmap.recycle()
            file
        }
}
