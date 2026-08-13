package com.dot.gallery.feature_node.depthphoto.renderer

import android.graphics.Bitmap
import android.view.Choreographer
import android.view.Surface
import android.view.TextureView
import com.google.android.filament.Camera
import com.google.android.filament.Engine
import com.google.android.filament.EntityManager
import com.google.android.filament.IndexBuffer
import com.google.android.filament.Material
import com.google.android.filament.MaterialInstance
import com.google.android.filament.RenderableManager
import com.google.android.filament.Renderer
import com.google.android.filament.Scene
import com.google.android.filament.SwapChain
import com.google.android.filament.Texture
import com.google.android.filament.TextureSampler
import com.google.android.filament.VertexBuffer
import com.google.android.filament.View
import com.google.android.filament.Viewport
import com.google.android.filament.android.UiHelper
import com.google.android.filament.android.TextureHelper
import com.google.android.filament.filamat.MaterialBuilder
import com.dot.gallery.feature_node.depthphoto.pipeline.LayeredDepthPackageReader
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.roundToInt

/** Gate 1 renderer: fixed bitmap plus finite synthetic inverse depth, no LDI or ML dependency. */
class FilamentDepthPhotoRenderer(
    private val surfaceHelper: UiHelper = UiHelper(UiHelper.ContextErrorPolicy.DONT_CHECK),
) : DepthPhotoRenderer, UiHelper.RendererCallback, Choreographer.FrameCallback {
    private lateinit var engine: Engine
    private lateinit var renderer: Renderer
    private lateinit var scene: Scene
    private lateinit var view: View
    private lateinit var camera: Camera
    private var swapChain: SwapChain? = null
    private var input: PrototypeRendererInput? = null
    private var bitmap: Bitmap? = null
    private var ownedPackageBitmap: Bitmap? = null
    private var translation = CameraTranslation(0f, 0f)
    private var translationProvider: ((Long) -> CameraTranslation)? = null
    private var entity = 0
    private var vertexBuffer: VertexBuffer? = null
    private var indexBuffer: IndexBuffer? = null
    private var material: Material? = null
    private var materialInstance: MaterialInstance? = null
    private var texture: Texture? = null
    private var layeredPackageResources: FilamentLayeredPackageResources? = null
    private var closed = false
    private var cameraEntity = 0

    private companion object {
        /** Engine creation/destruction must never overlap across viewer sessions. */
        private val filamentEngineLifecycleLock = Any()

        @Volatile
        private var filamentRuntimeInitialized = false

        /** Filament and filamat own process-global native state, not viewer-local state. */
        private fun ensureFilamentRuntimeInitialized() {
            if (filamentRuntimeInitialized) return
            synchronized(FilamentDepthPhotoRenderer::class.java) {
                if (!filamentRuntimeInitialized) {
                    com.google.android.filament.Filament.init()
                    MaterialBuilder.init()
                    filamentRuntimeInitialized = true
                }
            }
        }
    }

    fun attach(surfaceView: android.view.SurfaceView) {
        check(!closed)
        synchronized(filamentEngineLifecycleLock) {
            if (!::engine.isInitialized) createEngine()
            surfaceHelper.renderCallback = this
            surfaceHelper.attachTo(surfaceView)
        }
    }

    /** TextureView stays in Compose's normal view hierarchy across navigation. */
    fun attach(textureView: TextureView) {
        check(!closed)
        synchronized(filamentEngineLifecycleLock) {
            if (!::engine.isInitialized) createEngine()
            surfaceHelper.renderCallback = this
            surfaceHelper.attachTo(textureView)
        }
    }

    fun setBitmap(bitmap: Bitmap) {
        require(!bitmap.isRecycled)
        releasePackageBitmap()
        this.bitmap = bitmap
        rebuildSceneIfReady()
    }

    /** Loads a fully validated LDI package through the Gate 1 compatibility adapter. */
    fun setLayeredDepthPackage(directory: File) {
        val packageInput = LayeredDepthPrototypeAdapter().load(directory)
        val packageBitmap = Bitmap.createBitmap(packageInput.width, packageInput.height, Bitmap.Config.ARGB_8888)
        packageBitmap.setPixels(packageInput.argb, 0, packageInput.width, 0, 0, packageInput.width, packageInput.height)
        releasePackageBitmap()
        ownedPackageBitmap = packageBitmap
        bitmap = packageBitmap
        input = PrototypeRendererInput(packageInput.width, packageInput.height, packageInput.inverseDepth)
        rebuildSceneIfReady()
    }

    /** Renders independent package layers; callers must attach/create the renderer first. */
    fun setLayeredDepthLayers(directory: File) {
        check(::engine.isInitialized) { "Attach the renderer before loading layered package resources." }
        destroyRenderable()
        releasePackageBitmap()
        bitmap = null
        input = null
        layeredPackageResources?.close()
        layeredPackageResources = FilamentLayeredPackageResources(engine, scene).also {
            it.replace(LayeredDepthPackageReader().open(directory))
        }
    }

    override fun setInput(input: PrototypeRendererInput) {
        this.input = input
        rebuildSceneIfReady()
    }

    override fun setCameraTranslation(translation: CameraTranslation) {
        this.translation = translation
    }

    /** Called only from the render thread; avoids Compose state updates per sensor callback. */
    fun setCameraTranslationProvider(provider: ((Long) -> CameraTranslation)?) { translationProvider = provider }

    override fun onNativeWindowChanged(surface: Surface) {
        if (closed) return
        swapChain?.let(engine::destroySwapChain)
        swapChain = engine.createSwapChain(surface)
        // A cached package can outlive Android's native window. Re-upload the
        // renderable when a new Surface arrives so a second viewer entry does
        // not retain a scene tied to the previous, detached window.
        if (bitmap != null && input != null) rebuildSceneIfReady()
    }

    override fun onDetachedFromSurface() {
        if (closed) return
        swapChain?.let(engine::destroySwapChain)
        swapChain = null
    }

    override fun onResized(width: Int, height: Int) {
        if (closed) return
        view.viewport = Viewport(0, 0, width, height)
        // Fill the viewer with the photo rather than exposing the clear-color border.
        camera.setProjection(30.0, width.toDouble() / height.coerceAtLeast(1), .1, 10.0, Camera.Fov.VERTICAL)
    }

    override fun doFrame(frameTimeNanos: Long) {
        // A callback can already be queued while Compose disposes the old
        // viewer. Rendering it after Engine.destroy() races the next viewer
        // and can leave its Surface permanently black.
        if (closed) return
        renderFrame(frameTimeNanos)
        if (!closed) Choreographer.getInstance().postFrameCallback(this)
    }

    override fun renderFrame(frameTimeNanos: Long) {
        if (closed || !surfaceHelper.isReadyToRender) return
        val chain = swapChain ?: return
        val pose = translationProvider?.invoke(frameTimeNanos) ?: translation
        camera.lookAt(pose.x.toDouble(), pose.y.toDouble(), 2.0, 0.0, 0.0, 0.0, 0.0, 1.0, 0.0)
        if (renderer.beginFrame(chain, frameTimeNanos)) {
            renderer.render(view)
            renderer.endFrame()
        }
    }

    private fun createEngine() {
        ensureFilamentRuntimeInitialized()
        engine = Engine.create()
        renderer = engine.createRenderer()
        renderer.clearOptions = Renderer.ClearOptions().apply {
            clear = true
            clearColor = doubleArrayOf(0.02, 0.02, 0.02, 1.0)
        }
        scene = engine.createScene()
        view = engine.createView().apply {
            scene = this@FilamentDepthPhotoRenderer.scene
            isPostProcessingEnabled = false
            isFrustumCullingEnabled = false
        }
        cameraEntity = EntityManager.get().create()
        camera = engine.createCamera(cameraEntity).also { view.camera = it }
        Choreographer.getInstance().postFrameCallback(this)
    }

    private fun rebuildSceneIfReady() {
        val image = bitmap ?: return
        val source = input ?: return
        layeredPackageResources?.close(); layeredPackageResources = null
        check(image.width == source.width && image.height == source.height) { "Bitmap and depth dimensions must match" }
        destroyRenderable()
        val mesh = LayerMeshFactory.create(source.gridColumns, source.gridRows, source.width.toFloat() / source.height)
        displace(mesh.vertices, source)
        vertexBuffer = VertexBuffer.Builder().vertexCount(source.gridColumns * source.gridRows).bufferCount(1)
            .attribute(VertexBuffer.VertexAttribute.POSITION, 0, VertexBuffer.AttributeType.FLOAT3, 0, 20)
            .attribute(VertexBuffer.VertexAttribute.UV0, 0, VertexBuffer.AttributeType.FLOAT2, 12, 20).build(engine)
        vertexBuffer!!.setBufferAt(engine, 0, floatBuffer(mesh.vertices).asFloatBuffer())
        indexBuffer = IndexBuffer.Builder().indexCount(mesh.indices.size).bufferType(IndexBuffer.Builder.IndexType.UINT).build(engine)
        indexBuffer!!.setBuffer(engine, intBuffer(mesh.indices).asIntBuffer())
        texture = Texture.Builder().width(image.width).height(image.height).levels(1).sampler(Texture.Sampler.SAMPLER_2D).format(Texture.InternalFormat.RGBA8).build(engine)
        TextureHelper.setBitmap(engine, texture!!, 0, image)
        val packageBuffer = MaterialBuilder().name("DepthPhotoUnlit").platform(MaterialBuilder.Platform.MOBILE).shading(MaterialBuilder.Shading.UNLIT)
            .require(MaterialBuilder.VertexAttribute.UV0)
            .samplerParameter(MaterialBuilder.SamplerType.SAMPLER_2D, MaterialBuilder.SamplerFormat.FLOAT, MaterialBuilder.ParameterPrecision.DEFAULT, "color")
            .material("void material(inout MaterialInputs material) { prepareMaterial(material); material.baseColor = texture(materialParams_color, getUV0()); }")
            .optimization(MaterialBuilder.Optimization.NONE)
            .build(engine).also { check(it.isValid) { "Filament material compilation failed" } }.buffer
        packageBuffer.rewind()
        material = Material.Builder().payload(packageBuffer, packageBuffer.remaining()).build(engine)
        materialInstance = material!!.createInstance()
        materialInstance!!.setParameter(
            "color",
            texture!!,
            TextureSampler(
                TextureSampler.MinFilter.LINEAR,
                TextureSampler.MagFilter.LINEAR,
                TextureSampler.WrapMode.CLAMP_TO_EDGE,
            ),
        )
        entity = EntityManager.get().create()
        RenderableManager.Builder(1).boundingBox(com.google.android.filament.Box(-1f, -1f, -1f, 1f, 1f, 1f))
            .material(0, materialInstance!!).geometry(0, RenderableManager.PrimitiveType.TRIANGLES, vertexBuffer!!, indexBuffer!!).culling(false).build(engine, entity)
        scene.addEntity(entity)
    }

    private fun displace(vertices: FloatArray, source: PrototypeRendererInput) {
        for (i in vertices.indices step LayerMeshFactory.FLOATS_PER_VERTEX) {
            val u = vertices[i + 3]; val textureV = vertices[i + 4]
            // UV0 is vertically flipped for Filament's texture origin. Depth data
            // remains indexed in the source bitmap's top-to-bottom row order.
            val x = (u * (source.width - 1)).roundToInt()
            val y = ((1f - textureV) * (source.height - 1)).roundToInt()
            vertices[i + 2] = source.inverseDepth[y * source.width + x] * .14f
        }
    }

    private fun floatBuffer(values: FloatArray): ByteBuffer = ByteBuffer.allocateDirect(values.size * Float.SIZE_BYTES)
        .order(ByteOrder.nativeOrder()).also { it.asFloatBuffer().put(values) }

    private fun intBuffer(values: IntArray): ByteBuffer = ByteBuffer.allocateDirect(values.size * Int.SIZE_BYTES)
        .order(ByteOrder.nativeOrder()).also { it.asIntBuffer().put(values) }

    private fun bitmapBuffer(bitmap: Bitmap): ByteBuffer = ByteBuffer.allocateDirect(bitmap.byteCount)
        .order(ByteOrder.nativeOrder()).also { bitmap.copyPixelsToBuffer(it); it.rewind() }

    private fun destroyRenderable() {
        if (entity != 0) { scene.removeEntity(entity); engine.destroyEntity(entity); EntityManager.get().destroy(entity); entity = 0 }
        materialInstance?.let(engine::destroyMaterialInstance); materialInstance = null
        texture?.let(engine::destroyTexture); texture = null
        material?.let(engine::destroyMaterial); material = null
        vertexBuffer?.let(engine::destroyVertexBuffer); vertexBuffer = null
        indexBuffer?.let(engine::destroyIndexBuffer); indexBuffer = null
    }

    private fun releasePackageBitmap() {
        ownedPackageBitmap?.let { bitmap -> if (!bitmap.isRecycled) bitmap.recycle() }
        ownedPackageBitmap = null
    }

    override fun close() {
        if (closed) return
        closed = true
        Choreographer.getInstance().removeFrameCallback(this)
        translationProvider = null
        synchronized(filamentEngineLifecycleLock) {
            if (!::engine.isInitialized) return@synchronized
            // Complete the last submitted frame while the native window is
            // still valid. Detaching first lets the backend swap an in-flight
            // frame into an abandoned BufferQueue (EGL_BAD_SURFACE), which can
            // poison the following viewer's newly-created SwapChain.
            engine.flushAndWait()
            surfaceHelper.detach()
            surfaceHelper.renderCallback = null
            destroyRenderable()
            swapChain?.let(engine::destroySwapChain)
            swapChain = null
            layeredPackageResources?.close()
            layeredPackageResources = null
            engine.destroyRenderer(renderer)
            engine.destroyView(view)
            engine.destroyScene(scene)
            if (cameraEntity != 0) {
                engine.destroyCameraComponent(cameraEntity)
                EntityManager.get().destroy(cameraEntity)
                cameraEntity = 0
            }
            engine.flushAndWait()
            engine.destroy()
        }
        releasePackageBitmap()
        bitmap = null
        input = null
    }
}
