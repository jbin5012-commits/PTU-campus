package com.ptu.campus.wanxiao.capture

import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.LuminanceSource
import com.google.zxing.MultiFormatReader
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.ReaderException
import com.google.zxing.common.HybridBinarizer
import java.nio.ByteBuffer

/** 只解码屏幕/相机像素，不保存截图；返回官方二维码里的原始文本，绝不能自行拼码或改码。 */
internal object OfficialQrDecoder {
    /** 只认 QR_CODE，避免把其它码制误当设备码；所有入口共用同一组解码约束。 */
    private val HINTS: Map<DecodeHintType, Any> = mapOf(
        DecodeHintType.TRY_HARDER to true,
        DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE),
        DecodeHintType.CHARACTER_SET to "UTF-8",
    )

    /** 兼容原有截屏入口：ARGB_8888 像素数组。 */
    fun decodeArgb(pixels: IntArray, width: Int, height: Int): String? {
        if (width <= 0 || height <= 0 || pixels.size < width * height) return null
        return try {
            decodeSource(RGBLuminanceSource(width, height, pixels))
        } catch (_: ReaderException) {
            null
        }
    }

    /**
     * 直接解码相机 Y 平面亮度（YUV_420_888 的 plane[0]），不经过 ARGB 转换。
     *
     * @param rowStride 每行起始字节的跨度（≥ width，行尾可能有对齐填充）
     * @param rotationDegrees 需要顺时针旋转多少度才能把画面摆正（CameraX 的 rotationDegrees）
     */
    fun decodeYPlane(
        yPlane: ByteArray,
        width: Int,
        height: Int,
        rowStride: Int = width,
        rotationDegrees: Int = 0,
    ): String? {
        if (width <= 0 || height <= 0 || rowStride < width) return null
        val required = (height - 1).toLong() * rowStride + width
        if (required > yPlane.size) return null
        val rotation = normalizeRotation(rotationDegrees) ?: return null
        if (rotation == 0 && rowStride == width) {
            return decodeSource(PlanarYUVLuminanceSource(yPlane, width, height, 0, 0, width, height, false))
        }
        val compact = ByteArray(width * height)
        if (rowStride == width) {
            System.arraycopy(yPlane, 0, compact, 0, compact.size)
        } else {
            for (y in 0 until height) {
                System.arraycopy(yPlane, y * rowStride, compact, y * width, width)
            }
        }
        return decodeCompacted(compact, width, height, rotation)
    }

    /**
     * 直接解码 CameraX ImageAnalysis 的 YUV_420_888 Y 平面（[ByteBuffer] 版，避免额外 ByteArray 中转）。
     * 只读取亮度字节；pixelStride > 1 时跳过滤色/交错字节，不会触碰 U/V 平面。
     */
    fun decodeYuvBuffer(
        yBuffer: ByteBuffer,
        width: Int,
        height: Int,
        rowStride: Int,
        pixelStride: Int = 1,
        rotationDegrees: Int = 0,
    ): String? {
        if (width <= 0 || height <= 0 || rowStride < width || pixelStride <= 0) return null
        val required = (height - 1).toLong() * rowStride + (width - 1).toLong() * pixelStride + 1L
        if (required > yBuffer.limit()) return null
        val rotation = normalizeRotation(rotationDegrees) ?: return null
        val compact = ByteArray(width * height)
        val view = yBuffer.duplicate()
        for (y in 0 until height) {
            view.position(y * rowStride)
            if (pixelStride == 1) {
                view.get(compact, y * width, width)
            } else {
                for (x in 0 until width) {
                    compact[y * width + x] = view.get()
                    if (x < width - 1) view.position(view.position() + pixelStride - 1)
                }
            }
        }
        return decodeCompacted(compact, width, height, rotation)
    }

    /** 按顺时针 [rotationDegrees] 把紧凑亮度帧摆正，再交给 ZXing。 */
    private fun decodeCompacted(pixels: ByteArray, width: Int, height: Int, rotationDegrees: Int): String? {
        if (rotationDegrees == 0) {
            return decodeSource(PlanarYUVLuminanceSource(pixels, width, height, 0, 0, width, height, false))
        }
        val swapped = rotationDegrees == 90 || rotationDegrees == 270
        val outWidth = if (swapped) height else width
        val outHeight = if (swapped) width else height
        val rotated = ByteArray(pixels.size)
        for (y in 0 until height) {
            val row = y * width
            for (x in 0 until width) {
                val value = pixels[row + x]
                val index = when (rotationDegrees) {
                    90 -> x * outWidth + (height - 1 - y)
                    180 -> (height - 1 - y) * outWidth + (width - 1 - x)
                    else -> (width - 1 - x) * outWidth + y // 270
                }
                rotated[index] = value
            }
        }
        return decodeSource(PlanarYUVLuminanceSource(rotated, outWidth, outHeight, 0, 0, outWidth, outHeight, false))
    }

    private fun decodeSource(source: LuminanceSource): String? {
        val reader = MultiFormatReader().apply { setHints(HINTS) }
        return try {
            val bitmap = BinaryBitmap(HybridBinarizer(source))
            reader.decodeWithState(bitmap)?.text?.takeIf { it.isNotBlank() }
        } catch (_: ReaderException) {
            null
        } finally {
            reader.reset()
        }
    }

    private fun normalizeRotation(degrees: Int): Int? =
        when (val normalized = ((degrees % 360) + 360) % 360) {
            0, 90, 180, 270 -> normalized
            else -> null
        }
}
