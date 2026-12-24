package com.genesislab.christmas.core.room

import com.genesislab.christmas.core.model.Vec3

/** Positions must already be in the stage frame. Winding distinguishes floors from undersides. */
fun buildUpwardTriangles(vertices: List<Vec3>, indices: List<Int>): FloatArray {
    val result = FloatArray(indices.size / 3 * 9)
    var count = 0
    for (i in 0 until indices.size - 2 step 3) {
        val a = vertices.getOrNull(indices[i]) ?: continue
        val b = vertices.getOrNull(indices[i + 1]) ?: continue
        val c = vertices.getOrNull(indices[i + 2]) ?: continue
        val ux = b.x - a.x
        val uy = b.y - a.y
        val uz = b.z - a.z
        val vx = c.x - a.x
        val vy = c.y - a.y
        val vz = c.z - a.z
        val nx = uy * vz - uz * vy
        val ny = uz * vx - ux * vz
        val nz = ux * vy - uy * vx
        val norm2 = nx * nx + ny * ny + nz * nz
        if (!norm2.isFinite() || ny <= 0f || ny * ny < .72f * .72f * norm2) continue
        result[count++] = a.x
        result[count++] = a.y
        result[count++] = a.z
        result[count++] = b.x
        result[count++] = b.y
        result[count++] = b.z
        result[count++] = c.x
        result[count++] = c.y
        result[count++] = c.z
    }
    return if (count == result.size) result else result.copyOf(count)
}

class RoomMeshSurfaceIndex {
    private class Mesh(
        val id: String, val points: FloatArray, val minX: Float, val maxX: Float,
        val minZ: Float, val maxZ: Float, val minY: Float, val maxY: Float,
    )
    private val meshes = ArrayList<Mesh>()

    /** Takes ownership of the packed triangle buffer. */
    @Synchronized
    fun upsertMesh(
        id: String, triangles: FloatArray, minX: Float, maxX: Float, minZ: Float, maxZ: Float,
        minY: Float, maxY: Float,
    ) {
        require(triangles.size % 9 == 0)
        removeMesh(id)
        if (triangles.isNotEmpty()) meshes.add(Mesh(id, triangles, minX, maxX, minZ, maxZ, minY, maxY))
    }

    @Synchronized
    fun removeMesh(id: String) {
        val i = meshes.indexOfFirst { it.id == id }
        if (i >= 0) meshes.removeAt(i)
    }

    @Synchronized
    fun clear() = meshes.clear()

    @Synchronized
    fun sampleSupportHeight(x: Float, maxY: Float, z: Float): Float? {
        var best = Float.NEGATIVE_INFINITY
        for (m in meshes.indices) {
            val mesh = meshes[m]
            if (x < mesh.minX || x > mesh.maxX || z < mesh.minZ || z > mesh.maxZ ||
                mesh.minY > maxY || mesh.maxY <= best) continue
            val t = mesh.points
            var i = 0
            while (i < t.size) {
                val ax = t[i]
                val ay = t[i + 1]
                val az = t[i + 2]
                val bx = t[i + 3] - ax
                val bz = t[i + 5] - az
                val cx = t[i + 6] - ax
                val cz = t[i + 8] - az
                val det = bx * cz - bz * cx
                val u = ((x - ax) * cz - (z - az) * cx) / det
                val v = (bx * (z - az) - bz * (x - ax)) / det
                if (det != 0f && u >= 0f && v >= 0f && u + v <= 1f) {
                    val y = ay + u * (t[i + 4] - ay) + v * (t[i + 7] - ay)
                    if (y <= maxY && y > best) best = y
                }
                i += 9
            }
        }
        return if (best.isFinite()) best else null
    }
}
