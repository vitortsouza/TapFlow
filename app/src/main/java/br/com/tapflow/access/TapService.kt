package br.com.tapflow.access

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.os.Build
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import br.com.tapflow.data.TapLog
import br.com.tapflow.overlay.Overlays
import br.com.tapflow.playback.Player

/**
 * Serviço de acessibilidade: única parte do app que consegue disparar toques reais
 * em outros apps. Também mantém o processo vivo durante a reprodução.
 */
class TapService : AccessibilityService() {

    var screenW: Int = 0
        private set
    var screenH: Int = 0
        private set

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        TapLog.init(this)
        readScreenSize()
        Player.attach(this)
        Overlays.attach(this)
        Triggers.attach(this)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        Triggers.onEvent(event)
    }

    override fun onInterrupt() = Unit

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        shutdown()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        shutdown()
        super.onDestroy()
    }

    private fun shutdown() {
        if (instance === this) {
            Player.detach()
            Overlays.detach()
            Triggers.detach()
            instance = null
        }
    }

    fun readScreenSize() {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val wm = getSystemService(WINDOW_SERVICE) as WindowManager
                val b = wm.currentWindowMetrics.bounds
                screenW = b.width()
                screenH = b.height()
            }
        }
        if (screenW <= 0 || screenH <= 0) {
            val dm = resources.displayMetrics
            screenW = dm.widthPixels
            screenH = dm.heightPixels
        }
    }

    /** Dispara um caminho como um gesto único. */
    fun dispatchPath(path: Path, durationMs: Long, onEnd: ((Boolean) -> Unit)? = null) {
        if (durationMs <= 0) {
            onEnd?.invoke(false)
            return
        }
        val stroke = GestureDescription.StrokeDescription(path, 0L, durationMs.coerceAtLeast(1L))
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        val accepted = runCatching {
            dispatchGesture(gesture, object : GestureResultCallback() {
                override fun onCompleted(gestureDescription: GestureDescription?) {
                    onEnd?.invoke(true)
                }

                override fun onCancelled(gestureDescription: GestureDescription?) {
                    onEnd?.invoke(false)
                }
            }, null)
        }.getOrDefault(false)
        if (!accepted) onEnd?.invoke(false)
    }

    fun tap(px: Float, py: Float, holdMs: Long = 40L, onEnd: ((Boolean) -> Unit)? = null) {
        val path = Path().apply { moveTo(px, py) }
        dispatchPath(path, holdMs.coerceAtLeast(1L), onEnd)
    }

    /** Dois dedos: os strokes começam juntos e têm a mesma duração (P2). */
    fun dispatchTwoFingers(
        first: Path,
        second: Path,
        durationMs: Long,
        onEnd: ((Boolean) -> Unit)? = null
    ) {
        if (durationMs <= 0) {
            onEnd?.invoke(false)
            return
        }
        val d = durationMs.coerceAtLeast(1L)
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(first, 0L, d))
            .addStroke(GestureDescription.StrokeDescription(second, 0L, d))
            .build()
        val accepted = runCatching {
            dispatchGesture(gesture, object : GestureResultCallback() {
                override fun onCompleted(gestureDescription: GestureDescription?) = onEnd?.invoke(true) ?: Unit
                override fun onCancelled(gestureDescription: GestureDescription?) = onEnd?.invoke(false) ?: Unit
            }, null)
        }.getOrDefault(false)
        if (!accepted) onEnd?.invoke(false)
    }

    fun swipe(points: List<Pair<Float, Float>>, durationMs: Long, onEnd: ((Boolean) -> Unit)? = null) {
        if (points.size < 2) return
        val path = Path().apply {
            moveTo(points.first().first, points.first().second)
            for (i in 1 until points.size) lineTo(points[i].first, points[i].second)
        }
        dispatchPath(path, durationMs.coerceAtLeast(1L), onEnd)
    }

    companion object {
        @Volatile
        var instance: TapService? = null
            private set

        val isConnected: Boolean get() = instance != null
    }
}
