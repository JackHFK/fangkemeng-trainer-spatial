package com.example.fangkemeng.app

import com.pico.spatial.core.ecs.BoundingBox
import com.pico.spatial.core.ecs.resource.*
import com.pico.spatial.core.math.Vector3
import java.io.DataInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.roundToInt

/** 冻结网格直接写入连续缓冲区，避开逐顶点对象、装箱索引及 SDK 的第二次对象转换。 */
internal class PackedMesh private constructor(
    private val vertices: Int,
    private val indices: Int,
    private val hasUv: Boolean,
    private val vertexBytes: ByteArray,
    private val indexBytes: ByteArray,
    val bounds: BoundingBox,
) {
    fun create(name: String): MeshResource {
        val positionBytes = vertices * 12
        val uvBytes = if (hasUv) vertices * 8 else 0
        val descriptor = RawMeshDescriptorBuilder().use { builder ->
            fun attribute(kind: MeshVertexAttribute, type: MeshVertexAttributeType, offset: Int, stride: Int, layout: Int) {
                builder.streamLayout(RawMeshStreamLayout(0, offset, stride))
                builder.streamAttribute(RawMeshStreamAttribute(kind, type, type == MeshVertexAttributeType.UBYTE4, 0, layout))
            }
            attribute(MeshVertexAttribute.POSITION, MeshVertexAttributeType.FLOAT3, 0, 12, 0)
            attribute(MeshVertexAttribute.NORMAL, MeshVertexAttributeType.FLOAT3, positionBytes, 12, 1)
            if (hasUv) attribute(MeshVertexAttribute.UV0, MeshVertexAttributeType.FLOAT2, positionBytes * 2, 8, 2)
            attribute(MeshVertexAttribute.COLOR, MeshVertexAttributeType.UBYTE4,
                positionBytes * 2 + uvBytes, 4, if (hasUv) 3 else 2)
            builder.vertexCount(vertices).indexCount(indices).indexType(MeshIndexSizeType.UNSIGNED_INT)
                .boundingBox(bounds).addSubMesh(0, indices, 0, name, PrimitiveType.TRIANGLES).build()
        }
        descriptor.use { spec ->
            // createWithRawMesh 转移所有权；use 在成功转移后不会再次释放被 MeshResource 持有的数据。
            return RawMesh.create(spec).use { raw ->
                check(raw.populateVertexBuffer(0, object : RawMeshBufferWriter {
                    override fun write(buffer: ByteBuffer): Boolean {
                        buffer.put(vertexBytes)
                        return true
                    }
                })) { "顶点提交失败：$name" }
                check(raw.populateIndicesBuffer(object : RawMeshBufferWriter {
                    override fun write(buffer: ByteBuffer): Boolean {
                        buffer.put(indexBytes)
                        return true
                    }
                })) { "索引提交失败：$name" }
                MeshResource.createWithRawMesh(raw, name)
            }
        }
    }

    companion object {
        fun read(input: DataInputStream, vertices: Int, indices: Int, hasUv: Boolean = false,
                 flipV: Boolean = false, reverseWinding: Boolean = false, padding: Float): PackedMesh {
            val positionBytes = vertices * 12
            val uvBytes = if (hasUv) vertices * 8 else 0
            val bytes = ByteArray(positionBytes * 2 + uvBytes + vertices * 4)
            // 文件是大端浮点，原生缓冲区按设备字节序读取；连续读取避免每个分量访问压缩流。
            input.readFully(bytes, 0, positionBytes * 2 + uvBytes)
            if (ByteOrder.nativeOrder() == ByteOrder.LITTLE_ENDIAN) {
                for (offset in 0 until positionBytes * 2 + uvBytes step 4) {
                    val a = bytes[offset]; val b = bytes[offset + 1]
                    bytes[offset] = bytes[offset + 3]; bytes[offset + 1] = bytes[offset + 2]
                    bytes[offset + 2] = b; bytes[offset + 3] = a
                }
            }
            val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.nativeOrder())
            var minX = Float.POSITIVE_INFINITY; var minY = minX; var minZ = minX
            var maxX = Float.NEGATIVE_INFINITY; var maxY = maxX; var maxZ = maxX
            repeat(vertices) {
                val x = buffer.float; val y = buffer.float; val z = buffer.float
                require(x.isFinite() && y.isFinite() && z.isFinite()) { "网格位置无效" }
                minX = minOf(minX, x); minY = minOf(minY, y); minZ = minOf(minZ, z)
                maxX = maxOf(maxX, x); maxY = maxOf(maxY, y); maxZ = maxOf(maxZ, z)
            }
            if (hasUv && flipV) {
                repeat(vertices) { index ->
                    val offset = positionBytes * 2 + index * 8 + 4
                    buffer.putFloat(offset, 1f - buffer.getFloat(offset))
                }
            }
            buffer.position(positionBytes * 2 + uvBytes)
            repeat(vertices) {
                // 原 MeshModel 入口按四舍五入量化到 RGBA8；显式保持该结果，避免 FLOAT4 入口截断导致偏色。
                repeat(3) { buffer.put((input.readFloat().coerceIn(0f, 1f) * 255f).roundToInt().toByte()) }
                buffer.put(255.toByte())
            }
            val indexBytes = ByteArray(indices * 4)
            input.readFully(indexBytes)
            val indexBuffer = ByteBuffer.wrap(indexBytes).order(ByteOrder.BIG_ENDIAN)
            repeat(indices / 3) { triangle ->
                val offset = triangle * 12
                val a = indexBuffer.getInt(offset); val b = indexBuffer.getInt(offset + 4); val c = indexBuffer.getInt(offset + 8)
                require(a in 0 until vertices && b in 0 until vertices && c in 0 until vertices) { "网格索引越界" }
                // FVO1 只还原导出时交换的两个索引；FVO2 和首页资产保持原索引顺序。
                indexBuffer.order(ByteOrder.nativeOrder())
                indexBuffer.putInt(offset, a).putInt(offset + 4, if (reverseWinding) c else b)
                    .putInt(offset + 8, if (reverseWinding) b else c)
                indexBuffer.order(ByteOrder.BIG_ENDIAN)
            }
            val bounds = BoundingBox(
                Vector3((minX + maxX) * .5f, (minY + maxY) * .5f, (minZ + maxZ) * .5f),
                Vector3((maxX - minX) * .5f + padding, (maxY - minY) * .5f + padding, (maxZ - minZ) * .5f + padding))
            return PackedMesh(vertices, indices, hasUv, bytes, indexBytes, bounds)
        }
    }
}
