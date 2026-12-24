package com.racterai.app

import android.content.Context
import android.graphics.PixelFormat
import android.util.Log
import android.view.Choreographer
import android.view.SurfaceView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.padding
import com.google.android.filament.Camera
import com.google.android.filament.Filament
import com.google.android.filament.View
import com.google.android.filament.utils.KTX1Loader
import com.google.android.filament.utils.ModelViewer
import java.nio.ByteBuffer
import java.util.Locale
import kotlin.math.tan

private object VideoAvatarFilament {
    @Volatile private var initialized = false

    @Synchronized
    fun initialize() {
        if (!initialized) {
            // Loads libfilament-jni.so and registers Filament native methods.
            // This MUST happen before ModelViewer constructs Engine.create().
            Filament.init()
            initialized = true
        }
    }
}

private data class VideoAvatarSession(
    val viewer: ModelViewer,
    val frame: Choreographer.FrameCallback
)

private fun videoAvatarAsset(context: Context, name: String): ByteBuffer {
    val bytes = context.assets.open(name).use { it.readBytes() }
    require(bytes.size > 12) { "Missing or invalid asset: $name" }
    return ByteBuffer.allocateDirect(bytes.size).apply {
        put(bytes)
        flip()
    }
}

/**
 * New, isolated video-call avatar renderer.
 * Uses a separate model asset and a dedicated Filament session; it does not
 * depend on the retired Rocketbox renderer or character.glb pipeline.
 */
@Composable
internal fun VideoAvatarScene(
    modifier: Modifier = Modifier,
    speaking: Boolean
) {
    val latestSpeaking by rememberUpdatedState(speaking)
    val loaded = remember { mutableStateOf(false) }
    val error = remember { mutableStateOf<String?>(null) }

    Box(modifier.fillMaxSize().background(Color(0xFF263445)), contentAlignment = Alignment.Center) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { context ->
                val surface = SurfaceView(context).apply {
                    holder.setFormat(PixelFormat.OPAQUE)
                    setZOrderOnTop(false)
                    setBackgroundColor(android.graphics.Color.rgb(38, 52, 69))
                }
                try {
                    VideoAvatarFilament.initialize()
                    val viewer = ModelViewer(surface)
                    viewer.view.blendMode = View.BlendMode.OPAQUE
                    viewer.view.renderQuality = viewer.view.renderQuality.apply {
                        hdrColorBuffer = View.QualityLevel.MEDIUM
                    }
                    viewer.renderer.clearOptions = viewer.renderer.clearOptions.apply {
                        clear = true
                        clearColor = floatArrayOf(0.055f, 0.075f, 0.105f, 1f)
                    }

                    val ibl = KTX1Loader.createIndirectLight(
                        viewer.engine,
                        videoAvatarAsset(context, "default_env_ibl.ktx")
                    )
                    val indirectLight = requireNotNull(ibl.indirectLight) { "Environment IBL could not be created" }
                    indirectLight.intensity = 28_000.0f
                    viewer.scene.indirectLight = indirectLight
                    viewer.indirectLightCubemap = ibl.cubemap

                    val sky = KTX1Loader.createSkybox(
                        viewer.engine,
                        videoAvatarAsset(context, "default_env_skybox.ktx")
                    )
                    viewer.scene.skybox = sky.skybox
                    viewer.skyboxCubemap = sky.cubemap

                    viewer.loadModelGlb(videoAvatarAsset(context, "video_character.glb"))
                    val asset = requireNotNull(viewer.asset) { "video_character.glb could not be parsed" }
                    viewer.transformToUnitCube()
                    val visibleMeshes = asset.renderableEntities.count {
                        viewer.engine.renderableManager.getInstance(it) != 0
                    }
                    require(visibleMeshes > 0) { "The new avatar has no visible mesh" }

                    val camera = viewer.camera
                    val animator = viewer.animator
                    fun clipContaining(vararg words: String): Int {
                        if (animator == null) return -1
                        return (0 until animator.animationCount).firstOrNull { index ->
                            val label = animator.getAnimationName(index)?.lowercase(Locale.ROOT).orEmpty()
                            words.any { label.contains(it) }
                        } ?: -1
                    }
                    val idleClip = clipContaining("idle", "stand", "rest")
                    val talkClip = clipContaining("talk", "speaking", "conversation")
                    var activeClip = -1
                    var clipStartNanos = 0L
                    var lastSpeaking = false
                    var lastWidth = 0
                    var lastHeight = 0

                    val choreographer = Choreographer.getInstance()
                    val frame = object : Choreographer.FrameCallback {
                        override fun doFrame(frameTimeNanos: Long) {
                            if (!surface.isAttachedToWindow) return
                            try {
                                val width = surface.width.coerceAtLeast(1)
                                val height = surface.height.coerceAtLeast(1)
                                if (width != lastWidth || height != lastHeight) {
                                    lastWidth = width
                                    lastHeight = height
                                    val aspect = width.toDouble() / height.toDouble()
                                    val fov = 32.0
                                    camera.setProjection(fov, aspect, 0.05, 100.0, Camera.Fov.VERTICAL)
                                    val verticalFit = 2.08 / tan(Math.toRadians(fov / 2.0))
                                    val widthFit = 0.78 / (aspect * 2.0 * tan(Math.toRadians(fov / 2.0)))
                                    val distance = maxOf(verticalFit, widthFit, 3.15)
                                    camera.lookAt(0.0, 0.12, distance, 0.0, 0.0, 0.0, 0.0, 1.0, 0.0)
                                }

                                val talkingNow = latestSpeaking ||
                                    MainActivity.audioState == "output" ||
                                    MainActivity.audioState == "duplex"
                                val selected = if (talkingNow && talkClip >= 0) talkClip else idleClip
                                if (selected != activeClip || talkingNow != lastSpeaking) {
                                    activeClip = selected
                                    lastSpeaking = talkingNow
                                    clipStartNanos = frameTimeNanos
                                }
                                if (animator != null && activeClip >= 0) {
                                    val duration = animator.getAnimationDuration(activeClip).coerceAtLeast(0.05f)
                                    val elapsed = ((frameTimeNanos - clipStartNanos) / 1_000_000_000f) % duration
                                    animator.applyAnimation(activeClip, elapsed)
                                    animator.updateBoneMatrices()
                                }
                                viewer.render(frameTimeNanos)
                            } catch (failure: Throwable) {
                                Log.e("RacterAI", "New video avatar frame failed", failure)
                                error.value = failure.message ?: failure.javaClass.simpleName
                            }
                            if (surface.isAttachedToWindow) choreographer.postFrameCallback(this)
                        }
                    }
                    surface.tag = VideoAvatarSession(viewer, frame)
                    surface.addOnAttachStateChangeListener(object : android.view.View.OnAttachStateChangeListener {
                        override fun onViewAttachedToWindow(view: android.view.View) {
                            choreographer.removeFrameCallback(frame)
                            choreographer.postFrameCallback(frame)
                        }
                        override fun onViewDetachedFromWindow(view: android.view.View) {
                            choreographer.removeFrameCallback(frame)
                        }
                    })
                    surface.post {
                        if (surface.isAttachedToWindow) choreographer.postFrameCallback(frame)
                    }
                    loaded.value = true
                    Log.i("RacterAI", "New video avatar ready: meshes=$visibleMeshes, clips=${animator?.animationCount ?: 0}")
                } catch (failure: Throwable) {
                    error.value = failure.message ?: failure.javaClass.simpleName
                    Log.e("RacterAI", "New video avatar setup failed", failure)
                }
                surface
            },
            update = { },
            onRelease = { released: SurfaceView ->
                (released.tag as? VideoAvatarSession)?.let { session ->
                    Choreographer.getInstance().removeFrameCallback(session.frame)
                }
                // Filament 1.70 ModelViewer owns the SurfaceView detach cleanup.
                released.tag = null
            }
        )

        if (!loaded.value) {
            CircularProgressIndicator(color = Color.White)
        }
        error.value?.let { message ->
            Text("3D avatar load error: $message", color = Color.White, modifier = Modifier.align(Alignment.BottomCenter).padding(12.dp))
        }
    }
}
