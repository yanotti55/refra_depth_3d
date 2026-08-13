package com.dot.gallery.feature_node.depthphoto.renderer

import com.google.android.filament.Engine
import com.google.android.filament.EntityManager
import com.google.android.filament.IndexBuffer
import com.google.android.filament.Material
import com.google.android.filament.MaterialInstance
import com.google.android.filament.RenderableManager
import com.google.android.filament.Scene
import com.google.android.filament.Texture
import com.google.android.filament.TextureSampler
import com.google.android.filament.VertexBuffer
import com.google.android.filament.filamat.MaterialBuilder
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Owns independent Filament renderables created from an already validated LDI package. */
class FilamentLayeredPackageResources(
    private val engine: Engine,
    private val scene: Scene,
) : AutoCloseable {
    private val resources = mutableListOf<LayerResources>()
    private var material: Material? = null
    private var closed = false

    fun replace(packageInput: com.dot.gallery.feature_node.depthphoto.pipeline.RenderableLayeredDepthPackage) {
        check(!closed)
        clearLayers()
        val plans = LayeredDepthPackageMeshPlanner.create(packageInput)
        val layersById = packageInput.layers.associateBy { it.id }
        plans.forEach { planned ->
            val layer = requireNotNull(layersById[planned.id])
            resources += createLayer(planned.mesh, layer.colorRgb.readBytes(), layer.alpha.readBytes(), packageInput.manifest.width, packageInput.manifest.height)
        }
    }

    private fun createLayer(mesh: LayeredDepthMeshPlanner.Plan, colorBytes: ByteArray, alphaBytes: ByteArray, width: Int, height: Int): LayerResources {
        val vertexBuffer = VertexBuffer.Builder().vertexCount(mesh.columns * mesh.rows).bufferCount(1)
            .attribute(VertexBuffer.VertexAttribute.POSITION, 0, VertexBuffer.AttributeType.FLOAT3, 0, 20)
            .attribute(VertexBuffer.VertexAttribute.UV0, 0, VertexBuffer.AttributeType.FLOAT2, 12, 20)
            .build(engine)
        vertexBuffer.setBufferAt(engine, 0, floatBuffer(mesh.vertices).asFloatBuffer())
        val indexBuffer = IndexBuffer.Builder().indexCount(mesh.indices.size).bufferType(IndexBuffer.Builder.IndexType.UINT).build(engine)
        indexBuffer.setBuffer(engine, intBuffer(mesh.indices).asIntBuffer())
        val color = texture(width, height, Texture.InternalFormat.RGB8, Texture.Format.RGB, colorBytes)
        val alpha = texture(width, height, Texture.InternalFormat.R8, Texture.Format.R, alphaBytes)
        val instance = requireMaterial().createInstance()
        val sampler = TextureSampler(TextureSampler.MinFilter.LINEAR, TextureSampler.MagFilter.LINEAR, TextureSampler.WrapMode.CLAMP_TO_EDGE)
        instance.setParameter("color", color, sampler)
        instance.setParameter("alpha", alpha, sampler)
        val entity = EntityManager.get().create()
        RenderableManager.Builder(1)
            .boundingBox(com.google.android.filament.Box(-1f, -1f, -1f, 1f, 1f, 1f))
            .material(0, instance)
            .geometry(0, RenderableManager.PrimitiveType.TRIANGLES, vertexBuffer, indexBuffer)
            .culling(false)
            .build(engine, entity)
        scene.addEntity(entity)
        return LayerResources(entity, vertexBuffer, indexBuffer, color, alpha, instance)
    }

    private fun requireMaterial(): Material = material ?: run {
        val packageBuffer = MaterialBuilder().name("LayeredDepthUnlit").platform(MaterialBuilder.Platform.MOBILE)
            // Filamat's Android API exposes the standard transparent blend mode;
            // the shader below supplies the package's premultiplied RGB directly.
            .shading(MaterialBuilder.Shading.UNLIT).blending(MaterialBuilder.BlendingMode.TRANSPARENT)
            .depthWrite(false).depthCulling(true).require(MaterialBuilder.VertexAttribute.UV0)
            .samplerParameter(MaterialBuilder.SamplerType.SAMPLER_2D, MaterialBuilder.SamplerFormat.FLOAT, MaterialBuilder.ParameterPrecision.DEFAULT, "color")
            .samplerParameter(MaterialBuilder.SamplerType.SAMPLER_2D, MaterialBuilder.SamplerFormat.FLOAT, MaterialBuilder.ParameterPrecision.DEFAULT, "alpha")
            // The LDI stores premultiplied sRGB. Post processing is intentionally disabled
            // for center-view fidelity, so do not apply a second gamma conversion here.
            .material("void material(inout MaterialInputs material) { prepareMaterial(material); float a = texture(materialParams_alpha, getUV0()).r; vec3 premultiplied = texture(materialParams_color, getUV0()).rgb; material.baseColor = vec4(premultiplied, a); }")
            .build(engine).also { check(it.isValid) { "Filament layered material compilation failed" } }.buffer
        packageBuffer.rewind()
        Material.Builder().payload(packageBuffer, packageBuffer.remaining()).build(engine).also { material = it }
    }

    private fun texture(width: Int, height: Int, internalFormat: Texture.InternalFormat, format: Texture.Format, bytes: ByteArray): Texture {
        val texture = Texture.Builder().width(width).height(height).levels(1).sampler(Texture.Sampler.SAMPLER_2D).format(internalFormat).build(engine)
        texture.setImage(engine, 0, Texture.PixelBufferDescriptor(byteBuffer(bytes), format, Texture.Type.UBYTE))
        return texture
    }

    private fun clearLayers() {
        resources.asReversed().forEach { resource ->
            scene.removeEntity(resource.entity); engine.destroyEntity(resource.entity); EntityManager.get().destroy(resource.entity)
            engine.destroyMaterialInstance(resource.instance); engine.destroyTexture(resource.color); engine.destroyTexture(resource.alpha)
            engine.destroyVertexBuffer(resource.vertexBuffer); engine.destroyIndexBuffer(resource.indexBuffer)
        }
        resources.clear()
    }

    override fun close() { if (!closed) { closed = true; clearLayers(); material?.let(engine::destroyMaterial); material = null } }

    private fun byteBuffer(bytes: ByteArray): ByteBuffer = ByteBuffer.allocateDirect(bytes.size).order(ByteOrder.nativeOrder()).apply { put(bytes); rewind() }
    private fun floatBuffer(values: FloatArray): ByteBuffer = ByteBuffer.allocateDirect(values.size * Float.SIZE_BYTES).order(ByteOrder.nativeOrder()).apply { asFloatBuffer().put(values) }
    private fun intBuffer(values: IntArray): ByteBuffer = ByteBuffer.allocateDirect(values.size * Int.SIZE_BYTES).order(ByteOrder.nativeOrder()).apply { asIntBuffer().put(values) }
    private data class LayerResources(val entity: Int, val vertexBuffer: VertexBuffer, val indexBuffer: IndexBuffer, val color: Texture, val alpha: Texture, val instance: MaterialInstance)
}
