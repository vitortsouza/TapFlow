package br.com.tapflow.overlay

import android.view.accessibility.AccessibilityEvent

/**
 * Ponte entre o serviço de acessibilidade e a gravação "por eventos": quando a
 * gravação sem camada de captura está ativa, os toques são lidos dos eventos
 * TYPE_VIEW_CLICKED / TYPE_VIEW_LONG_CLICKED em vez de um overlay.
 */
object RecordBridge {

    @Volatile
    private var active: RecordOverlay? = null

    fun set(overlay: RecordOverlay) {
        active = overlay
    }

    fun clear(overlay: RecordOverlay) {
        if (active === overlay) active = null
    }

    fun onEvent(event: AccessibilityEvent?) {
        active?.onAccessibilityEvent(event)
    }
}
