package com.angelfirela.brawlermaker.core

import kotlin.math.sqrt

/** A 3D model in the shape the app works with, whichever file it came from. */
internal class Model3D(val nodes: List<Node>, val bones: List<Bone>, val meshes: List<Mesh>, val clips: List<Clip> = emptyList()) {
    /** [parent] is a position in [nodes], or -1. */
    class Node(val name: String, val parent: Int, val rest: Matrix)

    /** [inverse] takes a vertex from the mesh into the space of the node it follows. */
    class Bone(val node: Int, val inverse: Matrix)

    /** [texture] is a file name or picture number, and [color] what to use without one. */
    data class Material(val texture: String?, val color: Int = -1)

    /** Three numbers per position and normal, two per uv, four bones and weights per vertex. */
    class Mesh(
        val positions: DoubleArray, val normals: DoubleArray, val uvs: DoubleArray,
        val bones: IntArray, val weights: DoubleArray, val triangles: IntArray, val material: Material,
    ) {
        val vertices get() = positions.size / 3
    }

    class Clip(val name: String, val seconds: Double, private val tracks: Map<String, (Double) -> Matrix>) {
        fun local(node: Node, at: Double): Matrix? = tracks[node.name]?.invoke(at)
    }

    /** Where every node is in the world. */
    fun worlds(clip: Clip? = null, seconds: Double = 0.0): Array<Matrix> {
        val found = arrayOfNulls<Matrix>(nodes.size)
        fun world(i: Int): Matrix = found[i] ?: run {
            val node = nodes[i]
            val local = clip?.local(node, seconds) ?: node.rest
            (if (node.parent < 0) local else world(node.parent) * local).also { found[i] = it }
        }
        return Array(nodes.size, ::world)
    }

    /** The positions and normals of [mesh] once its bones have moved it. */
    fun posed(mesh: Mesh, worlds: Array<Matrix>): Pair<DoubleArray, DoubleArray> {
        val skin = Array(bones.size) { worlds[bones[it].node] * bones[it].inverse }
        val positions = DoubleArray(mesh.positions.size)
        val normals = DoubleArray(mesh.normals.size)
        for (v in 0 until mesh.vertices) {
            val m = DoubleArray(12)
            for (k in 0..3) {
                val weight = mesh.weights[v * 4 + k]
                if (weight == 0.0) continue
                val cells = skin[mesh.bones[v * 4 + k]].cells
                for (c in 0..11) m[c] += cells[c] * weight
            }
            val at = v * 3
            val x = mesh.positions[at]; val y = mesh.positions[at + 1]; val z = mesh.positions[at + 2]
            val nx = mesh.normals[at]; val ny = mesh.normals[at + 1]; val nz = mesh.normals[at + 2]
            for (r in 0..2) {
                positions[at + r] = m[r * 4] * x + m[r * 4 + 1] * y + m[r * 4 + 2] * z + m[r * 4 + 3]
                normals[at + r] = m[r * 4] * nx + m[r * 4 + 1] * ny + m[r * 4 + 2] * nz
            }
        }
        return positions to normals
    }

    companion object {
        /** Reads the game's own format. [visible] limits it to some parts, as in `robot.scw:head+body`. */
        fun of(scw: Scw, visible: Set<String>? = null): Model3D {
            val tree = scw.nodes
            val index = tree.withIndex().associate { (i, node) -> node.name to i }
            val nodes = tree.map { Node(it.name, index[it.parent] ?: -1, it.frames.firstOrNull()?.matrix() ?: Matrix.IDENTITY) }
            val textures = scw.chunks.filter { it.tag == "MATE" }.associate { chunk ->
                val text = chunk.data.toString(Charsets.ISO_8859_1)
                val length = (chunk.data[0].toInt() and 0xFF shl 8) or (chunk.data[1].toInt() and 0xFF)
                text.substring(2, 2 + length) to MODEL_TEXTURE.find(text)?.groupValues?.get(1)
            }
            val geometries = scw.geometries.associateBy { it.name }
            val bones = ArrayList<Bone>()
            val meshes = ArrayList<Mesh>()
            for (node in tree) for (instance in node.instances) {
                if (visible != null && node.name !in visible) continue
                val geometry = geometries[instance.target] ?: continue
                val first = bones.size
                if (instance.kind == "CONT") {
                    geometry.joints.mapTo(bones) { Bone(index[it.name] ?: 0, it.inverse * (geometry.bind ?: Matrix.IDENTITY)) }
                } else bones += Bone(index.getValue(node.name), Matrix.IDENTITY)
                meshes += geometry.toMeshes(first, instance.kind == "CONT") { Material(textures[it]) }
            }
            return Model3D(nodes, bones, meshes)
        }

        /** Only the movement in [scw], as one animation frozen at [frame]. */
        fun poseOf(scw: Scw, frame: Int): Clip = Clip("", 0.0, scw.nodes.filter { it.frames.isNotEmpty() }.associate { node ->
            val matrix = (node.frames.firstOrNull { it.number >= frame } ?: node.frames.last()).matrix()
            node.name to { _: Double -> matrix }
        })

        private fun Scw.Geometry.toMeshes(firstBone: Int, skinned: Boolean, material: (String) -> Material): List<Mesh> {
            fun find(vararg kinds: String) = sources.firstOrNull { it.kind in kinds }
            val position = find("POSITION", "VERTEX") ?: return emptyList()
            val positions = Scw.values(position)
            val normal = find("NORMAL")
            val normals = normal?.let(Scw::values)
            val uv = find("TEXCOORD")
            val uvs = uv?.let(Scw::values)
            return faceGroups().map { group ->
                val count = group.corners.size / group.inputs
                val outPositions = DoubleArray(count * 3)
                val outNormals = DoubleArray(count * 3)
                val outUvs = DoubleArray(count * 2)
                val outBones = IntArray(count * 4)
                val outWeights = DoubleArray(count * 4)
                for (i in 0 until count) {
                    fun corner(source: Scw.Source) = group.corners[i * group.inputs + source.index]
                    val p = corner(position)
                    positions.copyInto(outPositions, i * 3, p * position.stride, p * position.stride + 3)
                    if (normal != null) corner(normal).let { normals!!.copyInto(outNormals, i * 3, it * normal.stride, it * normal.stride + 3) }
                    if (uv != null) corner(uv).let { uvs!!.copyInto(outUvs, i * 2, it * uv.stride, it * uv.stride + 2) }
                    if (skinned && weights.size >= p * 8 + 8) for (k in 0..3) {
                        outBones[i * 4 + k] = firstBone + weights[p * 8 + k]
                        outWeights[i * 4 + k] = weights[p * 8 + 4 + k] / 65535.0
                    } else { outBones[i * 4] = firstBone; outWeights[i * 4] = 1.0 }
                }
                Mesh(outPositions, outNormals, outUvs, outBones, outWeights, IntArray(count) { it }, material(group.material))
            }
        }

        internal val MODEL_TEXTURE = Regex("sc3d/(?!\\w*lightmap)([\\w.-]+?\\.(?:pvr|ktx|png))")
    }
}

/** Smooth normals for models that come without any. */
internal fun normalsOf(positions: DoubleArray, triangles: IntArray): DoubleArray {
    val normals = DoubleArray(positions.size)
    for (t in triangles.indices step 3) {
        val (a, b, c) = Triple(triangles[t] * 3, triangles[t + 1] * 3, triangles[t + 2] * 3)
        fun side(to: Int, k: Int) = positions[to + k] - positions[a + k]
        val n = doubleArrayOf(
            side(b, 1) * side(c, 2) - side(b, 2) * side(c, 1),
            side(b, 2) * side(c, 0) - side(b, 0) * side(c, 2),
            side(b, 0) * side(c, 1) - side(b, 1) * side(c, 0),
        )
        for (corner in intArrayOf(a, b, c)) for (k in 0..2) normals[corner + k] += n[k]
    }
    for (i in normals.indices step 3) {
        val length = sqrt(normals[i] * normals[i] + normals[i + 1] * normals[i + 1] + normals[i + 2] * normals[i + 2])
        if (length > 0) for (k in 0..2) normals[i + k] /= length else normals[i + 1] = 1.0
    }
    return normals
}
