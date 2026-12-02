package com.zerok.lighthub.ui

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.os.Handler
import android.os.Looper
import android.util.Size
import android.view.Surface
import android.view.TextureView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import com.zerok.lighthub.ui.theme.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
internal fun WandColorPicker(channel: Int?, online: Boolean, onDismiss: () -> Unit, apply: (Int, Int) -> Unit) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val permission = Manifest.permission.CAMERA
    var allowed by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED)
    }
    var error by remember { mutableStateOf<String?>(null) }
    var sample by remember { mutableStateOf<CameraColor?>(null) }
    val preview = remember(context) { ColorPreview(context) { error = it } }
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed = it }
    LaunchedEffect(Unit) {
        if (!allowed) request.launch(permission)
    }
    DisposableEffect(lifecycle, allowed, preview) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    allowed = ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
                    if (allowed) preview.start()
                }
                Lifecycle.Event.ON_PAUSE -> {
                    preview.stop()
                    sample = null
                }
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        if (allowed && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) preview.start()
        onDispose {
            lifecycle.removeObserver(observer)
            preview.stop()
        }
    }
    LaunchedEffect(allowed, preview) {
        while (allowed) {
            sample = preview.sampleCenter()
            delay(200)
        }
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize()) {
            Column(
                Modifier.fillMaxSize().padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("相机取色", style = MaterialTheme.typography.headlineSmall)
                        if (channel != null) Text("CH $channel", style = MaterialTheme.typography.labelMedium)
                    }
                    TextButton(onClick = onDismiss) { Text("返回") }
                }
                Box(
                    Modifier.weight(1f).fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Color.Black),
                    contentAlignment = Alignment.Center,
                ) {
                    if (allowed) {
                        AndroidView(factory = { preview }, modifier = Modifier.fillMaxSize())
                        if (error == null) {
                            CameraReticle(Modifier.size(54.dp).semantics { contentDescription = "画面中心取色准星" })
                        } else {
                            Text(error.orEmpty(), Modifier.padding(16.dp), color = Color.White)
                        }
                    } else {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("取色需要相机权限", color = Color.White)
                            TextButton(onClick = { request.launch(permission) }) { Text("授权相机") }
                        }
                    }
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.size(26.dp).background(
                            sample?.let { Color(it.rgb) } ?: MaterialTheme.colorScheme.surfaceVariant,
                            CircleShape,
                        ),
                    )
                    val color = sample
                    Text(
                        color?.let { "H ${it.hue}° · S ${it.saturation}%" } ?: "将圆形准星对准目标颜色",
                        Modifier.weight(1f).padding(horizontal = 8.dp),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    com.zerok.lighthub.ui.theme.IosButton(enabled = online && color != null, onClick = {
                        color?.let { apply(it.hue, it.saturation) }
                        onDismiss()
                    }) { Text("应用取色") }
                }
            }
        }
    }
}

@Composable
private fun CameraReticle(modifier: Modifier) {
    Canvas(modifier) {
        val radius = size.minDimension / 2f - 2.dp.toPx()
        val arm = 7.dp.toPx()
        for ((color, stroke) in listOf(Color.Black.copy(alpha = 0.65f) to 4.dp, Color.White to 2.dp)) {
            val width = stroke.toPx()
            drawCircle(color, radius, style = Stroke(width))
            drawLine(color, center - Offset(arm, 0f), center + Offset(arm, 0f), width)
            drawLine(color, center - Offset(0f, arm), center + Offset(0f, arm), width)
        }
    }
}

private data class CameraColor(val rgb: Int, val hue: Int, val saturation: Int)

private class ColorPreview(context: Context, private val showError: (String?) -> Unit) :
    TextureView(context), TextureView.SurfaceTextureListener {

    private val manager = context.getSystemService(CameraManager::class.java)
    private val main = Handler(Looper.getMainLooper())
    private var running = false
    private var generation = 0
    private var surface: Surface? = null
    private var camera: CameraDevice? = null
    private var session: CameraCaptureSession? = null
    private var hasFrame = false
    private var previewSize: Size? = null
    private var sensorOrientation = 0
    private val pixels = IntArray(25)
    private val frame = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)

    init {
        surfaceTextureListener = this
    }

    fun start() {
        if (running) return
        running = true
        surfaceTexture?.let { open(it) }
    }

    fun stop() {
        running = false
        closeCamera()
    }

    fun sampleCenter(): CameraColor? {
        if (!isAvailable || !hasFrame) return null
        getBitmap(frame)
        frame.getPixels(pixels, 0, 5, 30, 30, 5, 5)
        val rgb = meanPreviewColor(pixels)
        val hsv = FloatArray(3)
        android.graphics.Color.colorToHSV(rgb, hsv)
        return CameraColor(rgb, hsv[0].roundToInt().mod(360), (hsv[1] * 100f).roundToInt())
    }

    override fun onSurfaceTextureAvailable(texture: SurfaceTexture, width: Int, height: Int) {
        if (running) open(texture)
    }

    override fun onSurfaceTextureSizeChanged(texture: SurfaceTexture, width: Int, height: Int) = updateTransform()

    override fun onSurfaceTextureDestroyed(texture: SurfaceTexture): Boolean {
        closeCamera()
        return true
    }

    override fun onSurfaceTextureUpdated(texture: SurfaceTexture) {
        hasFrame = running && session != null
    }

    @SuppressLint("MissingPermission")
    private fun open(texture: SurfaceTexture) {
        val token = ++generation
        showError(null)
        runCatching {
            val cameraManager = requireNotNull(manager)
            val id = cameraManager.cameraIdList.firstOrNull {
                val facing = cameraManager.getCameraCharacteristics(it).get(CameraCharacteristics.LENS_FACING)
                facing == CameraCharacteristics.LENS_FACING_BACK
            } ?: error("没有可用的后置相机")
            val characteristics = cameraManager.getCameraCharacteristics(id)
            val sizes = characteristics.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
                ?.getOutputSizes(SurfaceTexture::class.java).orEmpty()
            val size = sizes.minByOrNull { abs(it.width.toLong() * it.height - 1280L * 720L) }
                ?: error("相机不支持预览")
            previewSize = size
            sensorOrientation = characteristics.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 0
            texture.setDefaultBufferSize(size.width, size.height)
            updateTransform()
            val output = Surface(texture)
            surface = output
            cameraManager.openCamera(id, object : CameraDevice.StateCallback() {
                override fun onOpened(device: CameraDevice) {
                    if (token != generation) {
                        device.close()
                        return
                    }
                    camera = device
                    runCatching { beginPreview(device, output, token) }
                        .onFailure { fail(token, "无法启动相机预览") }
                }

                override fun onDisconnected(device: CameraDevice) {
                    device.close()
                    fail(token, "相机已断开")
                }

                override fun onError(device: CameraDevice, error: Int) {
                    device.close()
                    fail(token, "无法打开相机（$error）")
                }
            }, main)
        }.onFailure { fail(token, "无法打开后置相机") }
    }

    @Suppress("DEPRECATION")
    private fun beginPreview(device: CameraDevice, output: Surface, token: Int) {
        device.createCaptureSession(listOf(output), object : CameraCaptureSession.StateCallback() {
            override fun onConfigured(value: CameraCaptureSession) {
                if (token != generation) {
                    value.close()
                    return
                }
                session = value
                runCatching {
                    val request = device.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW)
                        .apply { addTarget(output) }.build()
                    value.setRepeatingRequest(request, null, main)
                }.onFailure { fail(token, "无法读取相机画面") }
            }

            override fun onConfigureFailed(value: CameraCaptureSession) {
                value.close()
                fail(token, "无法配置相机预览")
            }
        }, main)
    }

    private fun fail(token: Int, message: String) {
        if (token != generation) return
        closeCamera()
        showError(message)
    }

    private fun closeCamera() {
        generation++
        hasFrame = false
        session?.close()
        session = null
        camera?.close()
        camera = null
        surface?.release()
        surface = null
    }

    private fun updateTransform() {
        val size = previewSize ?: return
        if (width == 0 || height == 0) return
        val rotatedSensor = sensorOrientation % 180 != 0
        val bufferWidth = if (rotatedSensor) size.height else size.width
        val bufferHeight = if (rotatedSensor) size.width else size.height
        val rotation = display?.rotation ?: Surface.ROTATION_0
        val sideways = rotation == Surface.ROTATION_90 || rotation == Surface.ROTATION_270
        val viewedWidth = if (sideways) bufferHeight else bufferWidth
        val viewedHeight = if (sideways) bufferWidth else bufferHeight
        val scale = maxOf(width.toFloat() / viewedWidth, height.toFloat() / viewedHeight)
        val centerX = width / 2f
        val centerY = height / 2f
        setTransform(Matrix().apply {
            setScale(bufferWidth * scale / width, bufferHeight * scale / height, centerX, centerY)
            postRotate(-rotation * 90f, centerX, centerY)
        })
    }
}

internal fun meanPreviewColor(pixels: IntArray): Int {
    require(pixels.isNotEmpty())
    var red = 0
    var green = 0
    var blue = 0
    for (pixel in pixels) {
        red += (pixel ushr 16) and 255
        green += (pixel ushr 8) and 255
        blue += pixel and 255
    }
    return 0xFF000000.toInt() or ((red / pixels.size) shl 16) or
        ((green / pixels.size) shl 8) or (blue / pixels.size)
}
