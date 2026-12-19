package com.ptu.campus.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.view.Surface
import androidx.activity.compose.BackHandler
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.ptu.campus.ui.PtuTheme
import com.ptu.campus.wanxiao.capture.OfficialQrDecoder
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/** 遮罩/顶部标题/底部按钮统一用的深色半透明面板，保证任何主题下文字都可读。 */
private val ScannerPanelColor = Color(0xE60B0F16)

/**
 * 胖乖生活「设备二维码」全屏相机扫码覆盖层。
 *
 * 调用方负责在显示前拿到 CAMERA 权限（结合 [com.ptu.campus.pangguai.PangguaiCameraPolicy]），
 * 并在 onDecoded / onCancel / onError 里更新页面状态。onDecoded 只返回二维码原始文本，
 * 本组件不会打开链接或解析业务字段，完全交给上层 PangguaiQr 处理。
 *
 * - 优先后置相机，无后置时退回任意可用前置相机；无摄像头/权限缺失/绑定异常都只走 onError，不崩溃。
 * - 离开组合立即 unbindAll、清空分析器并关闭分析 executor；ON_STOP（锁屏/切后台）同样释放并调用 onCancel。
 * - 解码成功只通过 AtomicBoolean 门闩回调一次，之后立刻停止分析。
 */
@Composable
internal fun PangguaiCameraScanner(
    onDecoded: (String) -> Unit,
    onCancel: () -> Unit,
    onError: (String) -> Unit = {},
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val latestOnDecoded = rememberUpdatedState(onDecoded)
    val latestOnCancel = rememberUpdatedState(onCancel)
    val latestOnError = rememberUpdatedState(onError)
    val palette = PtuTheme.palette

    val previewView = remember(context) {
        PreviewView(context).apply {
            // TextureView 实现：避免 SurfaceView 穿透 Compose 的遮罩/按钮层。
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
            scaleType = PreviewView.ScaleType.FILL_CENTER
            contentDescription = "相机预览"
        }
    }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    // 成功门闩：只交付一次 onDecoded；取消门闩：只交付一次 onCancel。
    // 分开后即使上层在 onDecoded 里没有立刻移除覆盖层，取消/返回/ON_STOP 仍然有效。
    val decodedOnce = remember { AtomicBoolean(false) }
    val cancelled = remember { AtomicBoolean(false) }
    val disposed = remember { AtomicBoolean(false) }
    val releaseCameraRef = remember { AtomicReference<(() -> Unit)?>(null) }

    val cancelScan: () -> Unit = {
        if (cancelled.compareAndSet(false, true)) {
            releaseCameraRef.get()?.invoke()
            latestOnCancel.value()
        }
    }

    BackHandler { cancelScan() }

    DisposableEffect(lifecycleOwner, previewView, context) {
        disposed.set(false)
        val mainExecutor = ContextCompat.getMainExecutor(context)
        val analysisExecutor = Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "pangguai-camera-analysis").apply { isDaemon = true }
        }
        var provider: ProcessCameraProvider? = null
        var analysis: ImageAnalysis? = null
        var errorReported = false

        fun releaseCamera() {
            runCatching { analysis?.clearAnalyzer() }
            analysis = null
            runCatching { provider?.unbindAll() }
        }

        releaseCameraRef.set { releaseCamera() }

        fun reportError(message: String) {
            if (disposed.get() || errorReported) return
            errorReported = true
            errorMessage = message
            latestOnError.value(message)
        }

        fun analyzerFor(imageAnalysis: ImageAnalysis): ImageAnalysis.Analyzer = ImageAnalysis.Analyzer { image ->
            if (disposed.get() || cancelled.get() || decodedOnce.get()) {
                image.close()
                return@Analyzer
            }
            try {
                val yPlane = image.planes[0]
                val text = OfficialQrDecoder.decodeYuvBuffer(
                    yBuffer = yPlane.buffer,
                    width = image.width,
                    height = image.height,
                    rowStride = yPlane.rowStride,
                    pixelStride = yPlane.pixelStride,
                    rotationDegrees = image.imageInfo.rotationDegrees,
                )
                if (!text.isNullOrBlank() && decodedOnce.compareAndSet(false, true)) {
                    // 门闩已合并成功：立刻摘掉分析器（clearAnalyzer 线程安全且不阻塞），
                    // 后续帧不会再进入解码；主线程释放相机并只回调一次 onDecoded。
                    runCatching { imageAnalysis.clearAnalyzer() }
                    mainExecutor.execute {
                        // 若主线程处理回调前用户已经取消/退后台，则不再交付已过期的结果。
                        if (disposed.get() || cancelled.get()) return@execute
                        releaseCamera()
                        latestOnDecoded.value(text)
                    }
                }
            } catch (_: Exception) {
                // 单帧坏数据/解码异常只丢弃这一帧，不能让分析线程或相机挂掉。
            } finally {
                // 每一帧无论成功、空白还是异常都必须关闭，否则 ImageAnalysis 会停止供帧。
                image.close()
            }
        }

        fun bindCamera() {
            if (disposed.get() || cancelled.get() || decodedOnce.get()) return
            if (!context.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY)) {
                reportError("这台设备没有可用的摄像头，无法使用扫码")
                return
            }
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
                reportError("尚未授予相机权限，无法开启扫码")
                return
            }
            val providerFuture = try {
                ProcessCameraProvider.getInstance(context)
            } catch (_: Exception) {
                reportError("相机初始化失败，请稍后重试或手动输入设备码")
                return
            }
            providerFuture.addListener({
                if (disposed.get() || cancelled.get() || decodedOnce.get()) return@addListener
                try {
                    val cameraProvider = providerFuture.get()
                    provider = cameraProvider
                    val selector = when {
                        cameraProvider.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA) -> CameraSelector.DEFAULT_BACK_CAMERA
                        cameraProvider.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA) -> CameraSelector.DEFAULT_FRONT_CAMERA
                        else -> {
                            reportError("这台设备没有可用的后置或前置摄像头，无法扫码")
                            return@addListener
                        }
                    }
                    val rotation = runCatching { previewView.display?.rotation }.getOrNull() ?: Surface.ROTATION_0
                    val preview = Preview.Builder()
                        .setTargetRotation(rotation)
                        .build()
                        .also { it.setSurfaceProvider(previewView.surfaceProvider) }
                    val imageAnalysis = ImageAnalysis.Builder()
                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                        .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_YUV_420_888)
                        .setTargetRotation(rotation)
                        .build()
                    imageAnalysis.setAnalyzer(analysisExecutor, analyzerFor(imageAnalysis))
                    analysis = imageAnalysis
                    cameraProvider.bindToLifecycle(lifecycleOwner, selector, preview, imageAnalysis)
                } catch (e: Exception) {
                    if (disposed.get()) return@addListener
                    releaseCamera()
                    reportError(
                        when (e) {
                            is SecurityException -> "没有相机权限，无法开启扫码"
                            is IllegalArgumentException -> "相机当前不可用，请返回后重试"
                            else -> "相机启动失败，请确认摄像头可用且未被其它应用占用"
                        },
                    )
                }
            }, mainExecutor)
        }

        val lifecycleObserver = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                // 锁屏/切后台：释放相机并让上层关闭扫码覆盖层；不自动重绑，避免后台占用相机。
                cancelScan()
            }
        }
        lifecycleOwner.lifecycle.addObserver(lifecycleObserver)
        bindCamera()

        onDispose {
            disposed.set(true)
            releaseCameraRef.set(null)
            lifecycleOwner.lifecycle.removeObserver(lifecycleObserver)
            // 先取消分析器并解绑相机，再关闭 executor；shutdown（而非 shutdownNow）让已入队任务
            // 有机会执行到 image.close()，不会把 ImageProxy 丢在半路。
            releaseCamera()
            analysisExecutor.shutdown()
        }
    }

    Box(Modifier.fillMaxSize().background(Color(0xFF07090D))) {
        AndroidView(factory = { previewView }, modifier = Modifier.fillMaxSize())

        BoxWithConstraints(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
            // 横屏/小屏时收紧文案与留白，确保扫描区和 48dp 取消按钮始终可用。
            val compact = maxHeight < 420.dp
            Column(Modifier.fillMaxSize()) {
                Column(
                    Modifier.fillMaxWidth()
                        .background(ScannerPanelColor)
                        .padding(horizontal = 20.dp, vertical = if (compact) 8.dp else 12.dp),
                ) {
                    Text(
                        text = "扫描胖乖设备二维码",
                        color = Color.White,
                        fontSize = 18.sp,
                        lineHeight = 24.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (!compact) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "对准设备屏幕上的二维码",
                            color = Color(0xFFD4DCE8),
                            fontSize = 13.sp,
                            lineHeight = 18.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                Box(Modifier.weight(1f).fillMaxWidth()) {
                    ScanFrameOverlay()
                    errorMessage?.let { message ->
                        Column(
                            Modifier.align(Alignment.Center)
                                .fillMaxWidth()
                                .padding(horizontal = 24.dp)
                                .clip(RoundedCornerShape(18.dp))
                                .background(Color(0xF2101721))
                                .verticalScroll(rememberScrollState())
                                .padding(horizontal = 18.dp, vertical = 16.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text("无法扫码", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = message,
                                color = Color(0xFFE6ECF4),
                                fontSize = 14.sp,
                                lineHeight = 20.sp,
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                }

                Column(
                    Modifier.fillMaxWidth()
                        .background(ScannerPanelColor)
                        .padding(horizontal = 20.dp, vertical = if (compact) 8.dp else 12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    if (!compact) {
                        Text(
                            text = "只识别二维码，不会自动打开链接",
                            color = Color(0xFFC9D3E0),
                            fontSize = 12.sp,
                            lineHeight = 17.sp,
                            textAlign = TextAlign.Center,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(Modifier.height(10.dp))
                    }
                    Button(
                        onClick = cancelScan,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = palette.accent,
                            contentColor = palette.onAccent,
                        ),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                    ) {
                        Text(
                            text = "取消扫码",
                            fontSize = 16.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

/** 中间区域的取景遮罩：四块半透明 scrim 围出居中的扫描框，四角用高对比度括号提示对准位置。 */
@Composable
private fun ScanFrameOverlay() {
    Canvas(Modifier.fillMaxSize()) {
        if (size.width <= 0f || size.height <= 0f) return@Canvas
        val side = minOf(size.width * 0.72f, size.height * 0.82f)
        if (side <= 0f) return@Canvas
        val left = (size.width - side) / 2f
        val top = (size.height - side) / 2f
        val right = left + side
        val bottom = top + side

        val scrim = Color.Black.copy(alpha = 0.56f)
        drawRect(scrim, topLeft = Offset(0f, 0f), size = Size(size.width, top))
        drawRect(scrim, topLeft = Offset(0f, bottom), size = Size(size.width, size.height - bottom))
        drawRect(scrim, topLeft = Offset(0f, top), size = Size(left, side))
        drawRect(scrim, topLeft = Offset(right, top), size = Size(size.width - right, side))

        drawRoundRect(
            color = Color.White.copy(alpha = 0.35f),
            topLeft = Offset(left, top),
            size = Size(side, side),
            cornerRadius = CornerRadius(18.dp.toPx()),
            style = Stroke(width = 1.5.dp.toPx()),
        )

        val arm = minOf(side * 0.16f, 34.dp.toPx())
        val stroke = 4.dp.toPx()
        val shadow = 7.dp.toPx()
        fun bracket(cx: Float, cy: Float, dx: Float, dy: Float) {
            val horizontalEnd = Offset(cx + dx * arm, cy)
            val verticalEnd = Offset(cx, cy + dy * arm)
            for ((start, end) in listOf(Offset(cx, cy) to horizontalEnd, Offset(cx, cy) to verticalEnd)) {
                drawLine(Color.Black.copy(alpha = 0.45f), start, end, strokeWidth = shadow, cap = StrokeCap.Round)
                drawLine(Color.White, start, end, strokeWidth = stroke, cap = StrokeCap.Round)
            }
        }
        bracket(left, top, 1f, 1f)
        bracket(right, top, -1f, 1f)
        bracket(left, bottom, 1f, -1f)
        bracket(right, bottom, -1f, -1f)
    }
}
