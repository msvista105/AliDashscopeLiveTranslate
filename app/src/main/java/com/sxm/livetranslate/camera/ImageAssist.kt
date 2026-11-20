package com.sxm.livetranslate.camera

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.util.Size
import android.view.Surface
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import java.io.ByteArrayOutputStream
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * 画面辅助取景：Preview 供用户对准菜单/路牌，ImageAnalysis 每秒编码一帧 JPEG 交给 [onFrame]。
 * 官方建议不超过 2 张/秒；这里取 1 张/秒 —— 640×480 一帧约 150 token，再快成本就翻倍。
 */
class ImageAssist(
    private val context: Context,
    private val previewView: PreviewView,
    private val onFrame: (ByteArray) -> Unit,
    /** 相机不可用（无后摄、被别的 App 占用等）时回调，由界面收起取景。 */
    private val onUnavailable: () -> Unit = {},
) {
    companion object {
        private const val FRAME_INTERVAL_MS = 1000L
        private const val JPEG_QUALITY = 60
        private const val MAX_EDGE = 640
        private val TARGET_SIZE = Size(MAX_EDGE, 480)
    }

    private var executor: ExecutorService? = null
    private var provider: ProcessCameraProvider? = null
    private var lastFrameAt = 0L

    @Volatile
    private var running = false

    fun start(owner: LifecycleOwner) {
        if (running) return
        running = true
        val work = Executors.newSingleThreadExecutor()
        executor = work
        val future = ProcessCameraProvider.getInstance(context)
        future.addListener({
            if (!running) return@addListener
            val cameraProvider = try {
                future.get()
            } catch (_: Exception) {
                fail()
                return@addListener
            }
            bind(cameraProvider, owner, work)
        }, ContextCompat.getMainExecutor(context))
    }

    private fun bind(cameraProvider: ProcessCameraProvider, owner: LifecycleOwner, work: ExecutorService) {
        provider = cameraProvider
        val preview = Preview.Builder().build().also {
            it.setSurfaceProvider(previewView.surfaceProvider)
        }
        val analysis = ImageAnalysis.Builder()
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            .setResolutionSelector(
                ResolutionSelector.Builder()
                    .setResolutionStrategy(
                        ResolutionStrategy(
                            TARGET_SIZE,
                            ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER,
                        )
                    )
                    .build()
            )
            .build()
        analysis.targetRotation = previewView.display?.rotation ?: Surface.ROTATION_0
        analysis.setAnalyzer(work) { proxy ->
            // 回调在已停止时可能还会来一两帧，统一在这里挡掉
            if (!running) {
                proxy.close()
                return@setAnalyzer
            }
            val now = System.currentTimeMillis()
            if (now - lastFrameAt < FRAME_INTERVAL_MS) {
                proxy.close()
                return@setAnalyzer
            }
            lastFrameAt = now
            try {
                encode(proxy)?.let(onFrame)
            } catch (_: Exception) {
                // 单帧编码失败不打断取景，下一帧继续
            } finally {
                proxy.close()
            }
        }
        try {
            cameraProvider.unbindAll()
            cameraProvider.bindToLifecycle(
                owner, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis
            )
        } catch (_: Exception) {
            // 没有后摄或权限被撤：画面辅助不可用，语音翻译不受影响
            fail()
        }
    }

    /** 绑定失败就彻底归零，下一次进入前台或开始会话还能重新尝试。 */
    private fun fail() {
        running = false
        provider?.unbindAll()
        provider = null
        executor?.shutdown()
        executor = null
        onUnavailable()
    }

    private fun encode(proxy: ImageProxy): ByteArray? {
        val rotated = rotate(proxy.toBitmap(), proxy.imageInfo.rotationDegrees)
        // 相机给的可能是比目标更大的分辨率，统一缩到长边 ≤ 640：一帧约 150 token，成本可预期
        val longEdge = maxOf(rotated.width, rotated.height)
        val bitmap = if (longEdge > MAX_EDGE) {
            val ratio = MAX_EDGE.toFloat() / longEdge
            Bitmap.createScaledBitmap(
                rotated,
                (rotated.width * ratio).toInt(),
                (rotated.height * ratio).toInt(),
                true,
            )
        } else {
            rotated
        }
        val out = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out)
        return out.toByteArray()
    }

    private fun rotate(source: Bitmap, degrees: Int): Bitmap = if (degrees == 0) {
        source
    } else {
        Bitmap.createBitmap(
            source, 0, 0, source.width, source.height,
            Matrix().apply { postRotate(degrees.toFloat()) }, true,
        )
    }

    fun stop() {
        running = false
        provider?.unbindAll()
        provider = null
        executor?.shutdown()
        executor = null
    }
}