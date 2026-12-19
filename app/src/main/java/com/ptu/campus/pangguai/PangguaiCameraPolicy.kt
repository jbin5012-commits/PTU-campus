package com.ptu.campus.pangguai

/**
 * 胖乖生活「相机扫码」入口的纯 Kotlin 决策结果，主代理据此决定弹权限说明还是打开相机。
 *
 * 该类不依赖 Android，方便 JVM 单测；页面侧自行计算 hasCamera / granted / canAskAgain。
 */
internal enum class CameraGate {
    /** 有摄像头且已授权：直接显示 PangguaiCameraScanner。 */
    OPEN,

    /** 有摄像头、尚未申请过：发起 ActivityResultContracts.RequestPermission(CAMERA)。 */
    REQUEST_PERMISSION,

    /** 之前拒绝过但仍可再次弹出系统授权框：先解释用途，再重新申请。 */
    REQUEST_AGAIN,

    /** 已拒绝且系统不再允许弹框（「不再询问」/ Android 11+ 多次拒绝）：引导去应用系统设置。 */
    OPEN_SETTINGS,

    /** 设备没有可用摄像头：提示用户无法使用相机扫码，改用其它方式。 */
    NO_CAMERA,
}

/**
 * 相机扫码入口策略。纯函数，无 Android 依赖，可 JVM 单测。
 *
 * 页面侧参数来源：
 * - hasCamera = context.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY)
 * - granted = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PERMISSION_GRANTED
 * - permissionRequestedBefore = 之前是否已经发起过 CAMERA 权限申请（可持久化或 rememberSaveable）
 * - canAskAgain = ActivityCompat.shouldShowRequestPermissionRationale(activity, Manifest.permission.CAMERA)
 *   仅在「拒绝后」有意义；首次申请前通常是 false，因此必须先看 permissionRequestedBefore。
 */
internal object PangguaiCameraPolicy {
    fun decision(
        hasCamera: Boolean,
        granted: Boolean,
        permissionRequestedBefore: Boolean,
        canAskAgain: Boolean,
    ): CameraGate = when {
        // 无摄像头优先于权限：先告诉用户设备不支持，避免无意义地申请权限。
        !hasCamera -> CameraGate.NO_CAMERA
        granted -> CameraGate.OPEN
        !permissionRequestedBefore -> CameraGate.REQUEST_PERMISSION
        canAskAgain -> CameraGate.REQUEST_AGAIN
        else -> CameraGate.OPEN_SETTINGS
    }
}
