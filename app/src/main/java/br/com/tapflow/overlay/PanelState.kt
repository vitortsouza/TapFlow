package br.com.tapflow.overlay

/** Estado exibido na pílula flutuante. */
data class PanelState(
    val running: Boolean = false,
    val paused: Boolean = false,
    val index: Int = 0,
    val total: Int = 0,
    val pointsVisible: Boolean = true,
    val scriptName: String = ""
) {
    val counter: String get() = when {
        total <= 0 -> ""
        running -> "${index + 1}/$total"
        else -> "$total"
    }
}
