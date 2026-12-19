package com.ptu.campus

import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import com.ptu.campus.pangguai.CameraGate
import com.ptu.campus.pangguai.PangguaiCameraPolicy
import com.ptu.campus.wanxiao.capture.OfficialQrDecoder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.nio.ByteBuffer

/**
 * 胖乖生活相机扫码的纯 JVM 回归：
 * - QRCodeWriter 生成矩阵 → 亮度 Y 数据 → OfficialQrDecoder 解码（含 rowStride / pixelStride / 旋转）
 * - 空帧、非法参数、空值不崩溃
 * - PangguaiCameraPolicy 的权限/无摄像头状态机
 */
class PangguaiCameraTest {
    private val payload = "https://example.test/scan?IMEI=860000000000001&NQT=nqt-123&goodsId=g-1"

    private data class Gray(val width: Int, val height: Int, val pixels: ByteArray)

    /** 用 ZXing 自己的 QRCodeWriter 生成二维码，再放到指定画布中央的灰度亮度图。 */
    private fun qrFrame(
        text: String = payload,
        canvasWidth: Int = 360,
        canvasHeight: Int = 300,
        qrSize: Int = 240,
    ): Gray {
        val matrix = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, qrSize, qrSize)
        require(matrix.width <= canvasWidth && matrix.height <= canvasHeight) {
            "二维码 ${matrix.width}x${matrix.height} 超出画布 ${canvasWidth}x$canvasHeight"
        }
        val pixels = ByteArray(canvasWidth * canvasHeight) { WHITE }
        val originX = (canvasWidth - matrix.width) / 2
        val originY = (canvasHeight - matrix.height) / 2
        for (y in 0 until matrix.height) {
            for (x in 0 until matrix.width) {
                if (matrix[x, y]) pixels[(originY + y) * canvasWidth + originX + x] = BLACK
            }
        }
        return Gray(canvasWidth, canvasHeight, pixels)
    }

    /** 把灰度图顺时针旋转 0/90/180/270 度（非方形画布时交换宽高）。 */
    private fun rotateClockwise(src: Gray, degrees: Int): Gray {
        val normalized = ((degrees % 360) + 360) % 360
        if (normalized == 0) return src
        val swapped = normalized == 90 || normalized == 270
        val outWidth = if (swapped) src.height else src.width
        val outHeight = if (swapped) src.width else src.height
        val out = ByteArray(src.pixels.size)
        for (y in 0 until src.height) {
            for (x in 0 until src.width) {
                val index = when (normalized) {
                    90 -> x * outWidth + (src.height - 1 - y)
                    180 -> (src.height - 1 - y) * outWidth + (src.width - 1 - x)
                    else -> (src.width - 1 - x) * outWidth + y // 270
                }
                out[index] = src.pixels[y * src.width + x]
            }
        }
        return Gray(outWidth, outHeight, out)
    }

    /** 给每一行末尾加灰色垃圾字节，验证解码只读 width 个有效像素。 */
    private fun padRows(frame: Gray, extraBytes: Int, fillByte: Byte = 0x80.toByte()): ByteArray {
        val rowStride = frame.width + extraBytes
        val padded = ByteArray(rowStride * frame.height) { fillByte }
        for (y in 0 until frame.height) {
            System.arraycopy(frame.pixels, y * frame.width, padded, y * rowStride, frame.width)
        }
        return padded
    }

    // ---------- 解码：亮度帧 ----------

    @Test
    fun yPlane_plainFrame_decodesQrPayload() {
        val frame = qrFrame()
        assertEquals(payload, OfficialQrDecoder.decodeYPlane(frame.pixels, frame.width, frame.height))
    }

    @Test
    fun yPlane_rowStridePadding_isIgnored() {
        val frame = qrFrame()
        val rowStride = frame.width + 48
        val padded = padRows(frame, extraBytes = 48)

        assertEquals(
            payload,
            OfficialQrDecoder.decodeYPlane(padded, frame.width, frame.height, rowStride = rowStride),
        )
        // 同一个带 padding 的 Y 平面走 CameraX ByteBuffer 入口也必须解出同样内容。
        assertEquals(
            payload,
            OfficialQrDecoder.decodeYuvBuffer(ByteBuffer.wrap(padded), frame.width, frame.height, rowStride),
        )
    }

    @Test
    fun yuvBuffer_pixelStrideTwo_withRowPadding_isSupported() {
        val frame = qrFrame(canvasWidth = 320, canvasHeight = 320, qrSize = 240, text = payload)
        val pixelStride = 2
        val rowStride = frame.width * pixelStride + 32
        // 直接缓冲区（非堆数组）：更接近 CameraX 的真实 ImageProxy 平面。
        val buffer = ByteBuffer.allocateDirect(rowStride * frame.height)
        for (y in 0 until frame.height) {
            for (x in 0 until frame.width) {
                // 隔一个字节放一个 0xFF 的交错垃圾，确保解码器遵守 pixelStride 而不是误读它。
                buffer.put(y * rowStride + x * pixelStride + 1, 0xFF.toByte())
                buffer.put(y * rowStride + x * pixelStride, frame.pixels[y * frame.width + x])
            }
        }

        assertEquals(
            payload,
            OfficialQrDecoder.decodeYuvBuffer(
                yBuffer = buffer,
                width = frame.width,
                height = frame.height,
                rowStride = rowStride,
                pixelStride = pixelStride,
                rotationDegrees = 0,
            ),
        )
    }

    @Test
    fun yPlane_rotations90_180_270_restoreUprightQr_andSwapDimensions() {
        val upright = qrFrame(canvasWidth = 360, canvasHeight = 300, qrSize = 240)
        for (rotation in listOf(90, 180, 270)) {
            // 相机传感器帧先逆时针转 rotation 度；解码时传 rotationDegrees 顺时针转回来。
            val sensorFrame = rotateClockwise(upright, 360 - rotation)
            if (rotation == 90 || rotation == 270) {
                assertEquals("90/270 应交换宽高", 300, sensorFrame.width)
                assertEquals(360, sensorFrame.height)
            }
            val padded = padRows(sensorFrame, extraBytes = 24, fillByte = 0xA5.toByte())
            val stride = sensorFrame.width + 24

            assertEquals(
                "rotation=$rotation 必须还原为正向二维码",
                payload,
                OfficialQrDecoder.decodeYPlane(
                    yPlane = padded,
                    width = sensorFrame.width,
                    height = sensorFrame.height,
                    rowStride = stride,
                    rotationDegrees = rotation,
                ),
            )
            // ByteBuffer 入口同样要正确传递旋转角（带 pixelStride=1 的交错无关字节）。
            assertEquals(
                "YuvBuffer rotation=$rotation",
                payload,
                OfficialQrDecoder.decodeYuvBuffer(
                    yBuffer = ByteBuffer.wrap(padded),
                    width = sensorFrame.width,
                    height = sensorFrame.height,
                    rowStride = stride,
                    pixelStride = 1,
                    rotationDegrees = rotation,
                ),
            )
        }
    }

    @Test
    fun yPlane_rotationAnglesAreNormalized() {
        val upright = qrFrame()
        assertEquals(payload, OfficialQrDecoder.decodeYPlane(upright.pixels, upright.width, upright.height, rotationDegrees = 360))
        assertEquals(payload, OfficialQrDecoder.decodeYPlane(upright.pixels, upright.width, upright.height, rotationDegrees = -360))
        assertNull(OfficialQrDecoder.decodeYPlane(upright.pixels, upright.width, upright.height, rotationDegrees = 45))
    }

    @Test
    fun blankFrames_returnNull() {
        val width = 240
        val height = 180
        assertNull(OfficialQrDecoder.decodeYPlane(ByteArray(width * height) { 0xFF.toByte() }, width, height))
        assertNull(OfficialQrDecoder.decodeYPlane(ByteArray(width * height) { 0x80.toByte() }, width, height))
        assertNull(OfficialQrDecoder.decodeYPlane(ByteArray(width * height), width, height))
        assertNull(OfficialQrDecoder.decodeArgb(IntArray(width * height) { 0xFFFFFFFF.toInt() }, width, height))
        assertNull(OfficialQrDecoder.decodeYuvBuffer(ByteBuffer.allocate(width * height), width, height, width))
    }

    @Test
    fun malformedInputs_returnNullWithoutThrowing() {
        val frame = qrFrame()
        assertNull(OfficialQrDecoder.decodeYPlane(ByteArray(0), 0, 0))
        assertNull(OfficialQrDecoder.decodeYPlane(ByteArray(10), 4, 4))
        assertNull(OfficialQrDecoder.decodeYPlane(frame.pixels, -1, frame.height))
        assertNull(OfficialQrDecoder.decodeYPlane(frame.pixels, frame.width, frame.height, rowStride = frame.width - 1))
        assertNull(OfficialQrDecoder.decodeYuvBuffer(ByteBuffer.wrap(frame.pixels), frame.width, frame.height, frame.width, pixelStride = 0))
        assertNull(OfficialQrDecoder.decodeYuvBuffer(ByteBuffer.wrap(frame.pixels), frame.width, frame.height, rowStride = frame.width - 1))
        assertNull(OfficialQrDecoder.decodeYuvBuffer(ByteBuffer.allocate(10), 4, 4, rowStride = 4))
        assertNull(OfficialQrDecoder.decodeArgb(IntArray(0), 0, 0))
        assertNull(OfficialQrDecoder.decodeArgb(IntArray(3), 2, 2))
    }

    @Test
    fun decodeArgb_existingEntryPoint_stillDecodes() {
        val frame = qrFrame()
        val argb = IntArray(frame.width * frame.height) { i ->
            val gray = frame.pixels[i].toInt() and 0xFF
            (0xFF shl 24) or (gray shl 16) or (gray shl 8) or gray
        }
        assertEquals(payload, OfficialQrDecoder.decodeArgb(argb, frame.width, frame.height))
    }

    // ---------- 纯策略 ----------

    @Test
    fun policy_granted_opensCamera() {
        assertEquals(CameraGate.OPEN, PangguaiCameraPolicy.decision(hasCamera = true, granted = true, permissionRequestedBefore = false, canAskAgain = false))
        assertEquals(CameraGate.OPEN, PangguaiCameraPolicy.decision(hasCamera = true, granted = true, permissionRequestedBefore = true, canAskAgain = false))
    }

    @Test
    fun policy_notRequested_requestsPermissionEvenIfRationaleFlagIsFalse() {
        // 首次申请前 shouldShowRequestPermissionRationale 通常就是 false，必须先看 requestedBefore。
        assertEquals(CameraGate.REQUEST_PERMISSION, PangguaiCameraPolicy.decision(hasCamera = true, granted = false, permissionRequestedBefore = false, canAskAgain = false))
        assertEquals(CameraGate.REQUEST_PERMISSION, PangguaiCameraPolicy.decision(hasCamera = true, granted = false, permissionRequestedBefore = false, canAskAgain = true))
    }

    @Test
    fun policy_firstDenial_canAskAgain_explainsAndRequestsAgain() {
        assertEquals(CameraGate.REQUEST_AGAIN, PangguaiCameraPolicy.decision(hasCamera = true, granted = false, permissionRequestedBefore = true, canAskAgain = true))
    }

    @Test
    fun policy_deniedPermanently_goesToAppSettings() {
        assertEquals(CameraGate.OPEN_SETTINGS, PangguaiCameraPolicy.decision(hasCamera = true, granted = false, permissionRequestedBefore = true, canAskAgain = false))
    }

    @Test
    fun policy_noCamera_reportsMissingCameraForEveryPermissionState() {
        for (granted in listOf(false, true)) {
            for (requested in listOf(false, true)) {
                for (canAskAgain in listOf(false, true)) {
                    assertEquals(
                        "granted=$granted requested=$requested canAskAgain=$canAskAgain",
                        CameraGate.NO_CAMERA,
                        PangguaiCameraPolicy.decision(hasCamera = false, granted = granted, permissionRequestedBefore = requested, canAskAgain = canAskAgain),
                    )
                }
            }
        }
    }

    private companion object {
        val WHITE: Byte = 0xFF.toByte()
        val BLACK: Byte = 0x00
    }
}
