package br.com.tapflow.core

import android.graphics.Path

/**
 * Gestos compostos (P2): dois dedos em paralelo a partir de dois pontos normalizados.
 * `dispatchGesture` aceita múltiplos strokes; ambos precisam começar no mesmo instante.
 */
object MultiFinger {

    data class FingerPath(val points: List<Pair<Float, Float>>)

    /** Converte dois caminhos normalizados em Paths em pixels, com a mesma duração. */
    fun toPaths(
        first: FingerPath,
        second: FingerPath,
        w: Int,
        h: Int
    ): Pair<Path, Path>? {
        if (first.points.size < 2 || second.points.size < 2) return null
        return path(first.points, w, h) to path(second.points, w, h)
    }

    private fun path(points: List<Pair<Float, Float>>, w: Int, h: Int): Path = Path().apply {
        moveTo(points[0].first * w, points[0].second * h)
        for (i in 1 until points.size) lineTo(points[i].first * w, points[i].second * h)
    }
}
