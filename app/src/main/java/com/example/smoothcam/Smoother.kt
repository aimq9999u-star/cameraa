package com.example.smoothcam

/** Modul A: penghalus. Makin kecil alpha, makin halus (tapi makin "lambat" ngikutin). */
class Smoother(private val alpha: Float = 0.1f) {
    private var value = 0f
    private var initialized = false

    fun update(input: Float): Float {
        if (!initialized) { value = input; initialized = true }
        value += alpha * (input - value)
        return value
    }

    fun reset() { initialized = false }
}

/** Haluskan jalur gerakan (list posisi per frame) pakai moving average. Dipakai nanti di OpenCV. */
fun smoothPath(path: List<Float>, radius: Int = 15): List<Float> =
    path.indices.map { i ->
        val from = maxOf(0, i - radius)
        val to = minOf(path.lastIndex, i + radius)
        path.subList(from, to + 1).average().toFloat()
    }
