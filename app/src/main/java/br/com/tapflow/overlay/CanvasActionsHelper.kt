package br.com.tapflow.overlay

import android.graphics.Rect
import android.os.Bundle
import android.view.View
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityNodeProvider

/** Uma ação desenhada em Canvas exposta ao leitor de tela (TalkBack). */
data class CanvasAction(val label: String, val bounds: Rect, val onClick: () -> Unit)

/**
 * Expõe botões desenhados em Canvas como nós virtuais de acessibilidade.
 * O leitor de tela consegue focar cada botão pelo nome e ativá-lo com toque duplo.
 */
class CanvasActionsHelper(
    private val host: View,
    private val actions: () -> List<CanvasAction>
) : View.AccessibilityDelegate() {

    private val provider = object : AccessibilityNodeProvider() {
        override fun createAccessibilityNodeInfo(virtualViewId: Int): AccessibilityNodeInfo? {
            val list = actions()
            if (virtualViewId == HOST_ID) {
                val hostNode = AccessibilityNodeInfo.obtain(host)
                hostNode.packageName = host.context.packageName
                hostNode.className = "android.view.View"
                list.forEachIndexed { i, _ -> hostNode.addChild(host, i) }
                val loc = IntArray(2)
                host.getLocationOnScreen(loc)
                hostNode.setBoundsInScreen(
                    Rect(loc[0], loc[1], loc[0] + host.width, loc[1] + host.height)
                )
                return hostNode
            }
            val a = list.getOrNull(virtualViewId) ?: return null
            val node = AccessibilityNodeInfo.obtain()
            node.packageName = host.context.packageName
            node.className = "android.widget.Button"
            node.contentDescription = a.label
            node.text = a.label
            node.isEnabled = true
            node.isClickable = true
            node.isFocusable = true
            node.isVisibleToUser = true
            node.setSource(host, virtualViewId)
            node.setParent(host)
            node.setBoundsInParent(a.bounds)
            val loc = IntArray(2)
            host.getLocationOnScreen(loc)
            val screen = Rect(a.bounds)
            screen.offset(loc[0], loc[1])
            node.setBoundsInScreen(screen)
            node.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_CLICK)
            return node
        }

        override fun performAction(virtualViewId: Int, action: Int, arguments: Bundle?): Boolean {
            if (virtualViewId == HOST_ID) return false
            if (action == AccessibilityNodeInfo.ACTION_CLICK) {
                val a = actions().getOrNull(virtualViewId) ?: return false
                a.onClick()
                return true
            }
            return false
        }
    }

    init {
        host.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
    }

    override fun getAccessibilityNodeProvider(host: View): AccessibilityNodeProvider = provider

    fun notifyChanged() {
        runCatching { host.sendAccessibilityEvent(AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED) }
    }

    private companion object {
        const val HOST_ID = -1
    }
}
