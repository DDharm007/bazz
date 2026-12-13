package com.example.visualization

import android.opengl.Matrix
import android.view.Choreographer
import android.view.Surface
import android.view.TextureView
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import com.google.android.filament.Camera
import com.google.android.filament.Engine
import com.google.android.filament.EntityManager
import com.google.android.filament.Filament
import com.google.android.filament.IndirectLight
import com.google.android.filament.LightManager
import com.google.android.filament.Renderer
import com.google.android.filament.Scene
import com.google.android.filament.Skybox
import com.google.android.filament.SwapChain
import com.google.android.filament.View
import com.google.android.filament.Viewport
import com.google.android.filament.gltfio.AssetLoader
import com.google.android.filament.gltfio.FilamentAsset
import com.google.android.filament.gltfio.Gltfio
import com.google.android.filament.gltfio.ResourceLoader
import com.google.android.filament.gltfio.UbershaderProvider
import kotlin.math.cos
import kotlin.math.sin

/**
 * Native Google Filament glTF 2.0 (.glb) PBR renderer for OnePlus Nord Buds 3R & OPPO Enco Air5.
 * Loads real multi-node GLB assets and animates `case_lid`, `left_earbud`, and `right_earbud` nodes
 * driven by [AnimationTargets] and [CaseController].
 */
@Composable
fun FilamentGlbViewport(
    model: EarbudModelAsset,
    lidAngleDeg: Float,
    leftLift: Float,
    rightLift: Float,
    controller: CaseController,
    onFallbackRequired: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var initFailed by remember { mutableStateOf(false) }

    val stateRef = remember {
        object {
            var lidDeg = lidAngleDeg
            var left = leftLift
            var right = rightLift
            var yaw = controller.yawDeg
            var pitch = controller.pitchDeg
            var zoom = controller.zoom
        }
    }
    stateRef.lidDeg = lidAngleDeg
    stateRef.left = leftLift
    stateRef.right = rightLift
    stateRef.yaw = controller.yawDeg
    stateRef.pitch = controller.pitchDeg
    stateRef.zoom = controller.zoom

    val holder = remember(model) { FilamentSceneHolder() }

    DisposableEffect(model) {
        onDispose {
            holder.destroy()
        }
    }

    if (initFailed) {
        onFallbackRequired()
        return
    }

    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            TextureView(ctx).apply {
                isOpaque = false
                surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                    override fun onSurfaceTextureAvailable(
                        surfaceTexture: android.graphics.SurfaceTexture,
                        width: Int,
                        height: Int
                    ) {
                        val ok = holder.init(
                            context = context,
                            surface = Surface(surfaceTexture),
                            width = width,
                            height = height,
                            model = model,
                            stateProvider = {
                                FilamentFrameParams(
                                    lidAngleDeg = stateRef.lidDeg,
                                    leftLift = stateRef.left,
                                    rightLift = stateRef.right,
                                    yawDeg = stateRef.yaw,
                                    pitchDeg = stateRef.pitch,
                                    zoom = stateRef.zoom
                                )
                            }
                        )
                        if (!ok) {
                            initFailed = true
                            onFallbackRequired()
                        }
                    }

                    override fun onSurfaceTextureSizeChanged(
                        surfaceTexture: android.graphics.SurfaceTexture,
                        width: Int,
                        height: Int
                    ) {
                        holder.resize(width, height)
                    }

                    override fun onSurfaceTextureDestroyed(
                        surfaceTexture: android.graphics.SurfaceTexture
                    ): Boolean {
                        holder.destroy()
                        return true
                    }

                    override fun onSurfaceTextureUpdated(
                        surfaceTexture: android.graphics.SurfaceTexture
                    ) = Unit
                }
            }
        }
    )
}

private data class FilamentFrameParams(
    val lidAngleDeg: Float,
    val leftLift: Float,
    val rightLift: Float,
    val yawDeg: Float,
    val pitchDeg: Float,
    val zoom: Float
)

private class FilamentSceneHolder {
    private var engine: Engine? = null
    private var renderer: Renderer? = null
    private var scene: Scene? = null
    private var view: View? = null
    private var camera: Camera? = null
    private var cameraEntity: Int = 0
    private var swapChain: SwapChain? = null
    private var surface: Surface? = null
    private var assetLoader: AssetLoader? = null
    private var resourceLoader: ResourceLoader? = null
    private var materialProvider: UbershaderProvider? = null
    private var asset: FilamentAsset? = null
    private var keyLight: Int = 0
    private var rimLight: Int = 0
    private var indirectLight: IndirectLight? = null
    private var skybox: Skybox? = null
    private var choreographer: Choreographer? = null
    private var frameCallback: Choreographer.FrameCallback? = null
    private var isActive = false

    private val matrixScratch = FloatArray(16)

    fun init(
        context: android.content.Context,
        surface: Surface,
        width: Int,
        height: Int,
        model: EarbudModelAsset,
        stateProvider: () -> FilamentFrameParams
    ): Boolean {
        return try {
            Filament.init()
            Gltfio.init()

            val eng = Engine.create()
            engine = eng
            this.surface = surface
            swapChain = eng.createSwapChain(surface)
            renderer = eng.createRenderer()
            scene = eng.createScene()
            view = eng.createView()

            cameraEntity = EntityManager.get().create()
            camera = eng.createCamera(cameraEntity)

            skybox = Skybox.Builder()
                .color(0.027f, 0.231f, 0.400f, 1.0f) // Ocean Blue #073B66
                .build(eng)
            scene?.skybox = skybox

            // Soft 3-band spherical harmonics studio ambient so GLB materials always shine
            val bands = floatArrayOf(
                0.78f, 0.86f, 0.96f,
                0.14f, 0.18f, 0.24f,
                0.18f, 0.22f, 0.28f,
                -0.08f, -0.06f, -0.02f,
                0.04f, 0.05f, 0.06f,
                0.02f, 0.03f, 0.05f,
                -0.02f, -0.02f, -0.01f,
                0.05f, 0.06f, 0.07f,
                0.03f, 0.04f, 0.06f
            )
            indirectLight = IndirectLight.Builder()
                .irradiance(3, bands)
                .intensity(26_000f)
                .build(eng)
            scene?.indirectLight = indirectLight

            keyLight = EntityManager.get().create()
            LightManager.Builder(LightManager.Type.DIRECTIONAL)
                .color(1.0f, 0.99f, 0.97f)
                .intensity(95_000f)
                .direction(-0.45f, -0.75f, -0.55f)
                .castShadows(false)
                .build(eng, keyLight)
            scene?.addEntity(keyLight)

            rimLight = EntityManager.get().create()
            LightManager.Builder(LightManager.Type.DIRECTIONAL)
                .color(0.45f, 0.78f, 1.0f)
                .intensity(55_000f)
                .direction(0.60f, 0.35f, 0.72f)
                .castShadows(false)
                .build(eng, rimLight)
            scene?.addEntity(rimLight)

            materialProvider = UbershaderProvider(eng)
            assetLoader = AssetLoader(eng, materialProvider!!, EntityManager.get())
            resourceLoader = ResourceLoader(eng)

            val glbBuffer = ModelLoader.loadGlbBuffer(context, model) ?: return false
            val loaded = assetLoader?.createAsset(glbBuffer) ?: return false
            resourceLoader?.loadResources(loaded)
            loaded.releaseSourceData()
            scene?.addEntities(loaded.entities)
            asset = loaded

            view?.scene = scene
            view?.camera = camera
            resize(width, height)

            isActive = true
            choreographer = Choreographer.getInstance()
            frameCallback = object : Choreographer.FrameCallback {
                override fun doFrame(frameTimeNanos: Long) {
                    if (!isActive) return
                    choreographer?.postFrameCallback(this)
                    renderFrame(frameTimeNanos, stateProvider())
                }
            }
            choreographer?.postFrameCallback(frameCallback!!)
            true
        } catch (_: Throwable) {
            destroy()
            false
        }
    }

    fun resize(width: Int, height: Int) {
        if (width <= 0 || height <= 0) return
        view?.viewport = Viewport(0, 0, width, height)
        val aspect = width.toDouble() / height.toDouble()
        camera?.setProjection(38.0, aspect, 0.05, 25.0, Camera.Fov.VERTICAL)
    }

    private fun renderFrame(frameTimeNanos: Long, params: FilamentFrameParams) {
        val eng = engine ?: return
        val sc = swapChain ?: return
        val rend = renderer ?: return
        val vw = view ?: return
        val cam = camera ?: return

        val radius = (1.68f / params.zoom).toDouble()
        val yawRad = Math.toRadians(params.yawDeg.toDouble())
        val pitchRad = Math.toRadians(params.pitchDeg.toDouble())
        val eyeX = radius * cos(pitchRad) * sin(yawRad)
        val eyeY = radius * sin(pitchRad) + 0.06
        val eyeZ = radius * cos(pitchRad) * cos(yawRad)
        cam.lookAt(eyeX, eyeY, eyeZ, 0.0, 0.05, 0.0, 0.0, 1.0, 0.0)

        // Drive real GLB node transforms for lid hinge and left/right earbuds
        asset?.let { gltf ->
            val tm = eng.transformManager
            val lidEntity = gltf.getFirstEntityByName("case_lid")
            if (lidEntity != 0) {
                val inst = tm.getInstance(lidEntity)
                if (inst != 0) {
                    Matrix.setIdentityM(matrixScratch, 0)
                    Matrix.translateM(matrixScratch, 0, 0f, 0.06f, -0.17f)
                    Matrix.rotateM(matrixScratch, 0, -params.lidAngleDeg, 1f, 0f, 0f)
                    tm.setTransform(inst, matrixScratch)
                }
            }
            val leftEntity = gltf.getFirstEntityByName("left_earbud")
            if (leftEntity != 0) {
                val inst = tm.getInstance(leftEntity)
                if (inst != 0) {
                    Matrix.setIdentityM(matrixScratch, 0)
                    Matrix.translateM(
                        matrixScratch,
                        0,
                        -0.145f - params.leftLift * 0.14f,
                        0.06f + params.leftLift * 0.34f,
                        params.leftLift * 0.12f
                    )
                    Matrix.rotateM(matrixScratch, 0, params.leftLift * 18f, 0f, 1f, 0f)
                    tm.setTransform(inst, matrixScratch)
                }
            }
            val rightEntity = gltf.getFirstEntityByName("right_earbud")
            if (rightEntity != 0) {
                val inst = tm.getInstance(rightEntity)
                if (inst != 0) {
                    Matrix.setIdentityM(matrixScratch, 0)
                    Matrix.translateM(
                        matrixScratch,
                        0,
                        0.145f + params.rightLift * 0.14f,
                        0.06f + params.rightLift * 0.34f,
                        params.rightLift * 0.12f
                    )
                    Matrix.rotateM(matrixScratch, 0, -params.rightLift * 18f, 0f, 1f, 0f)
                    tm.setTransform(inst, matrixScratch)
                }
            }
        }

        if (rend.beginFrame(sc, frameTimeNanos)) {
            rend.render(vw)
            rend.endFrame()
        }
    }

    fun destroy() {
        isActive = false
        frameCallback?.let { choreographer?.removeFrameCallback(it) }
        frameCallback = null
        choreographer = null
        try {
            val eng = engine ?: return
            asset?.let {
                scene?.removeEntities(it.entities)
                assetLoader?.destroyAsset(it)
            }
            asset = null
            resourceLoader?.destroy()
            assetLoader?.destroy()
            materialProvider?.destroyMaterials()
            materialProvider?.destroy()
            indirectLight?.let { eng.destroyIndirectLight(it) }
            skybox?.let { eng.destroySkybox(it) }
            if (keyLight != 0) eng.destroyEntity(keyLight)
            if (rimLight != 0) eng.destroyEntity(rimLight)
            if (cameraEntity != 0) eng.destroyCameraComponent(cameraEntity)
            view?.let { eng.destroyView(it) }
            scene?.let { eng.destroyScene(it) }
            renderer?.let { eng.destroyRenderer(it) }
            swapChain?.let { eng.destroySwapChain(it) }
            eng.destroy()
        } catch (_: Throwable) {
            // Safely release even if native engine already shut down
        } finally {
            surface?.release()
            surface = null
            engine = null
        }
    }
}
