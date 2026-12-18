package com.coachchicken

import android.content.Context
import android.util.Log
import android.view.Choreographer
import android.view.Surface
import android.view.TextureView
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.viewinterop.AndroidView
import com.coachchicken.core.BoneMap
import com.coachchicken.core.CharacterFrame
import com.coachchicken.core.CharacterPose
import com.coachchicken.core.CharacterRig
import com.coachchicken.core.Landmark
import com.coachchicken.core.Vec3
import com.coachchicken.core.CharacterDriver
import com.coachchicken.core.HumanJoint
import com.coachchicken.core.orbitAngles
import com.coachchicken.core.SteadyCamera
import com.coachchicken.core.GroundAnchor
import com.coachchicken.core.FramingPull
import com.coachchicken.core.CHARACTER_MATERIAL
import com.coachchicken.core.CAMERA_FAR
import com.coachchicken.core.CAMERA_NEAR
import com.coachchicken.core.pictureVerticalFov
import com.coachchicken.core.cameraUpInModel
import com.coachchicken.core.floorUnder
import com.google.android.filament.Camera
import com.google.android.filament.Colors
import com.google.android.filament.Engine
import com.google.android.filament.EntityManager
import com.google.android.filament.IndirectLight
import com.google.android.filament.LightManager
import com.google.android.filament.Renderer
import com.google.android.filament.Scene
import com.google.android.filament.SwapChain
import com.google.android.filament.View
import com.google.android.filament.Viewport
import com.google.android.filament.android.UiHelper
import com.google.android.filament.gltfio.AssetLoader
import com.google.android.filament.gltfio.FilamentAsset
import com.google.android.filament.gltfio.Gltfio
import com.google.android.filament.gltfio.ResourceLoader
import com.google.android.filament.gltfio.UbershaderProvider
import java.nio.ByteBuffer
import java.nio.ByteOrder

actual val drawsCharacter: Boolean = true

/** Where the build puts the character (app/build.gradle.kts copies it from the private assets repository; docs/CHARACTERS.md). */
private const val CHARACTER_DIR = "character"
private const val TAG = "CharacterPlayer"

@Composable
actual fun CharacterPlayer(landmarks: List<Landmark>, aspect: Float, screenUp: () -> Vec3?, front: Boolean, tint: Color, orbit: () -> Float, planking: Boolean, pictureView: () -> FloatArray, pan: () -> FloatArray, modifier: Modifier, onCamera: (CharacterFrame, CharacterFrame, Map<HumanJoint, Vec3>) -> Unit, detector: String) {
    if (LocalInspectionMode.current || !filamentLoaded) return // previews and Paparazzi have no GPU (nor Filament's native code)
    val context = LocalContext.current
    val rig = remember { loadRig(context) } ?: return
    val stage = remember { FilamentStage(context, rig) }
    val driver = remember { CharacterDriver(rig) } // learns this player's proportions, so the limbs fit them
    if (driver.detector != detector) driver.detector = detector // heavy: drawn as seen on a ground calibrated once
    val latest by rememberUpdatedState(Input(landmarks, aspect, screenUp, front, planking, pictureView))
    stage.tint = tint
    stage.orbitSource = orbit
    stage.panSource = pan
    stage.onCamera = onCamera
    stage.mirror = front
    DisposableEffect(stage) {
        stage.poseSource = {
            val input = latest
            driver.pose(input.landmarks, input.screenUp(), input.front, input.planking, input.aspect)?.let { p ->
                val v = input.pictureView()
                p to p.frameFor(input.landmarks, input.aspect.toDouble(), input.screenUp()?.let { cameraUpInModel(it, input.front) })?.over(input.aspect.toDouble(), v[0].toDouble(), v[1].toDouble(), v[2].toDouble(), v[3].toDouble())
                    ?.withPerspective(pictureVerticalFov(input.aspect.toDouble()), floorUnder(p.joints, rig.floorHeight), p.joints[HumanJoint.HIPS]) // the phone's lens, so the ground recedes as it did; never under the floor
            }
        }
        onDispose { stage.destroy() }
    }
    AndroidView(factory = { TextureView(it).also(stage::attach) }, modifier = modifier)
}

/** Filament's and gltfio's native code, loaded once; false off a phone (the JVM of the screenshot tests). */
private val filamentLoaded: Boolean by lazy {
    runCatching { Gltfio.init() }.onFailure { Log.w(TAG, "Filament's native code didn't load: no 3D character", it) }.isSuccess
}

private class Input(
    val landmarks: List<Landmark>, val aspect: Float, val screenUp: () -> Vec3?, val front: Boolean, val planking: Boolean, val pictureView: () -> FloatArray,
)

private fun loadRig(context: Context): CharacterRig? = runCatching {
    CharacterRig.parse(context.assets.open("$CHARACTER_DIR/rig.txt").bufferedReader().readText(), BoneMap.CC_BASE)
}.onFailure { Log.e(TAG, "No character in the app's assets: the build should have refused to run without one", it) }.getOrNull()

/**
 * One Filament engine drawing the character into a transparent TextureView, on the main thread, once per display frame. The scene is
 * the detector's (levelled) space, seen by an orthographic camera fitted so the character lies over the player in the picture
 * ([CharacterPose.frameFor]); the view is the camera frame's box.
 */
private class FilamentStage(context: Context, private val rig: CharacterRig) {
    var poseSource: () -> Pair<CharacterPose, CharacterFrame?>? = { null }
    var tint: Color = Color.White
    var orbitSource: () -> Float = { 0f }
    var panSource: () -> FloatArray = { floatArrayOf(0f, 0f, 0f) }
    var onCamera: (CharacterFrame, CharacterFrame, Map<HumanJoint, Vec3>) -> Unit = { _, _, _ -> }
    private var drawn: Map<HumanJoint, Vec3> = emptyMap()
    var mirror = false
    private val steady = SteadyCamera() // the fitted camera, steadied: refitted raw every frame it shook the whole world
    private val ground = GroundAnchor() // the world's floor, held still under a plank
    private val pull = FramingPull() // the camera backed off to show the whole player once they're in the field
    private var floorY: Double? = null
    private var orbitStartNanos = 0L
    private var tinted: Color? = null

    private val engine: Engine
    private val renderer: Renderer
    private val scene: Scene
    private val view: View
    private val camera: Camera
    private val cameraEntity: Int
    private val sun: Int
    private val indirect: IndirectLight
    private val materials: UbershaderProvider
    private val assetLoader: AssetLoader
    private val resourceLoader: ResourceLoader
    private val asset: FilamentAsset
    private val uiHelper = UiHelper(UiHelper.ContextErrorPolicy.DONT_CHECK)
    private var swapChain: SwapChain? = null
    private var running = false
    private var framed = false
    private var held: CharacterFrame? = null

    /** Each rig bone's node in the .glb (its transform instance); core computes the matrices (CharacterRig.matrices). */
    private val nodes: Map<String, Int>

    init {
        engine = Engine.create()
        renderer = engine.createRenderer()
        scene = engine.createScene()
        view = engine.createView()
        cameraEntity = EntityManager.get().create()
        camera = engine.createCamera(cameraEntity)
        view.scene = scene
        view.camera = camera
        view.blendMode = View.BlendMode.TRANSLUCENT // over the field, which Compose draws
        renderer.clearOptions = renderer.clearOptions.apply { clear = true; clearColor = doubleArrayOf(0.0, 0.0, 0.0, 0.0) }

        sun = EntityManager.get().create()
        LightManager.Builder(LightManager.Type.SUN)
            .color(1f, 0.96f, 0.88f).intensity(100_000f).direction(-0.4f, -1f, -0.5f).castShadows(false)
            .build(engine, sun)
        scene.addEntity(sun)
        // a soft sky-coloured fill from every side (one band of spherical harmonics: a constant), so the shadowed side isn't black
        indirect = IndirectLight.Builder().irradiance(1, floatArrayOf(0.85f, 0.9f, 1f)).intensity(30_000f).build(engine)
        scene.indirectLight = indirect

        materials = UbershaderProvider(engine)
        assetLoader = AssetLoader(engine, materials, EntityManager.get())
        resourceLoader = ResourceLoader(engine)
        val bytes = context.assets.open("$CHARACTER_DIR/character.glb").use { it.readBytes() }
        val buffer = ByteBuffer.allocateDirect(bytes.size).order(ByteOrder.nativeOrder()).put(bytes).also { it.flip() }
        asset = assetLoader.createAsset(buffer) ?: error("Filament could not read the character's .glb")
        resourceLoader.loadResources(asset)
        asset.releaseSourceData()
        scene.addEntities(asset.entities)

        val tm = engine.transformManager
        nodes = rig.nodeNames.mapNotNull { name ->
            val entity = asset.getFirstEntityByName(name)
            if (entity == 0) null else name to tm.getInstance(entity)
        }.toMap()
        if (nodes.size < rig.nodeNames.size) Log.w(TAG, "${rig.nodeNames.filter { it !in nodes }} are not nodes of the .glb") // an older .glb has no shadow

        uiHelper.isOpaque = false
        uiHelper.renderCallback = object : UiHelper.RendererCallback {
            override fun onNativeWindowChanged(surface: Surface) {
                swapChain?.let(engine::destroySwapChain)
                swapChain = engine.createSwapChain(surface, uiHelper.swapChainFlags)
            }
            override fun onDetachedFromSurface() {
                swapChain?.let { engine.destroySwapChain(it); engine.flushAndWait() }
                swapChain = null
            }
            override fun onResized(width: Int, height: Int) {
                view.viewport = Viewport(0, 0, width, height)
            }
        }
    }

    fun attach(texture: TextureView) {
        uiHelper.attachTo(texture)
        running = true
        Choreographer.getInstance().postFrameCallback(frame)
    }

    private fun frameCamera(f: CharacterFrame) {
        val b = f.frustum(CAMERA_NEAR)
        camera.setProjection(if (f.perspective) Camera.Projection.PERSPECTIVE else Camera.Projection.ORTHO, b[0], b[1], b[2], b[3], CAMERA_NEAR, CAMERA_FAR)
        val at = f.eye + f.forward
        camera.lookAt(f.eye.x, f.eye.y, f.eye.z, at.x, at.y, at.z, f.up.x, f.up.y, f.up.z)
    }

    private val frame = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            if (!running) return
            Choreographer.getInstance().postFrameCallback(this)
            val posed = poseSource()
            val t = frameTimeNanos / 1e9
            if (posed != null) {
                val g = ground.update(posed.first.joints, rig.floorHeight, t)
                floorY = g?.y
                apply(posed.first, g)
                drawn = rig.drawnJoints(posed.first)
                posed.second?.let { fit -> held = steady.update(fit, t) } // otherwise the last fit stands
            }
            held?.let { f ->
                val amount = orbitSource()
                val orbited = if (amount > 0.01f) {
                    if (orbitStartNanos == 0L) orbitStartNanos = frameTimeNanos
                    val (yaw, pitch) = orbitAngles((frameTimeNanos - orbitStartNanos) / 1e9)
                    f.orbited(f.eye + f.forward * f.focus, yaw * amount, pitch * amount) // about the steadied body's middle
                } else { orbitStartNanos = 0L; f }
                // then pulled back to the whole player as the field comes in and the drift starts (after the drift, which swung the
                // feet out of view)
                val view = pull.update(orbited, drawn.values, amount.toDouble(), t, floorY)
                val p = panSource() // the phone's turn, in the camera (sliding the view showed its edge)
                val camera = view.panned(p[0].toDouble(), p[1].toDouble(), p[2].toDouble(), mirror)
                frameCamera(camera); framed = true
                onCamera(f, camera, drawn)
            }
            if (tint != tinted) {
                tinted = tint
                for (m in asset.instance.materialInstances) if (m.name == CHARACTER_MATERIAL) m.setParameter("baseColorFactor", Colors.RgbaType.SRGB, tint.red, tint.green, tint.blue, 1f)
            }
            val chain = swapChain ?: return
            if (!framed) return // nothing fitted yet: nowhere sensible to look
            if (renderer.beginFrame(chain, frameTimeNanos)) {
                renderer.render(view)
                renderer.endFrame()
            }
        }
    }

    private fun apply(pose: CharacterPose, ground: Vec3?) {
        val tm = engine.transformManager
        tm.openLocalTransformTransaction()
        for ((name, m) in rig.matrices(pose, ground)) tm.setTransform(nodes[name] ?: continue, m) // rotation, stretch, grounding: all core's
        tm.commitLocalTransformTransaction()
        asset.instance.animator.updateBoneMatrices() // the skin follows the nodes
    }

    fun destroy() {
        running = false
        Choreographer.getInstance().removeFrameCallback(frame)
        uiHelper.detach()
        scene.removeEntities(asset.entities)
        assetLoader.destroyAsset(asset)
        materials.destroyMaterials()
        materials.destroy()
        assetLoader.destroy()
        resourceLoader.destroy()
        engine.destroyEntity(sun)
        EntityManager.get().destroy(sun)
        engine.destroyIndirectLight(indirect)
        engine.destroyRenderer(renderer)
        engine.destroyView(view)
        engine.destroyScene(scene)
        engine.destroyCameraComponent(cameraEntity)
        EntityManager.get().destroy(cameraEntity)
        engine.destroy()
    }
}
