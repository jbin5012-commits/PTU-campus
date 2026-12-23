package com.ptu.campus.ui

data class CropTranslation(val x: Float, val y: Float)
enum class ExifOrientationAction { IDENTITY, FLIP_H, ROTATE_180, FLIP_V, TRANSPOSE, ROTATE_90, TRANSVERSE, ROTATE_270 }

object IdCardCropGeometry {
    const val MIN_SCALE = 1f
    const val MAX_SCALE = 2.5f

    fun orientationAction(orientation: Int): ExifOrientationAction = when (orientation) {
        2 -> ExifOrientationAction.FLIP_H
        3 -> ExifOrientationAction.ROTATE_180
        4 -> ExifOrientationAction.FLIP_V
        5 -> ExifOrientationAction.TRANSPOSE
        6 -> ExifOrientationAction.ROTATE_90
        7 -> ExifOrientationAction.TRANSVERSE
        8 -> ExifOrientationAction.ROTATE_270
        else -> ExifOrientationAction.IDENTITY
    }

    fun clampTranslation(
        sourceWidth: Float,
        sourceHeight: Float,
        viewportWidth: Float,
        viewportHeight: Float,
        scale: Float,
        offsetX: Float,
        offsetY: Float,
    ): CropTranslation {
        require(sourceWidth > 0f && sourceHeight > 0f)
        require(viewportWidth > 0f && viewportHeight > 0f)
        require(scale.isFinite() && scale in MIN_SCALE..MAX_SCALE)
        val baseScale = maxOf(viewportWidth / sourceWidth, viewportHeight / sourceHeight) * scale
        val maxX = ((sourceWidth * baseScale - viewportWidth) / 2f).coerceAtLeast(0f)
        val maxY = ((sourceHeight * baseScale - viewportHeight) / 2f).coerceAtLeast(0f)
        return CropTranslation(offsetX.coerceIn(-maxX, maxX), offsetY.coerceIn(-maxY, maxY))
    }

    fun normalizedOffset(offset: Float, viewportSize: Float): Float {
        require(viewportSize > 0f)
        return offset / viewportSize
    }
}
