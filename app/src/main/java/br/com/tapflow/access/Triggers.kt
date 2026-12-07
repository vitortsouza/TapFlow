package br.com.tapflow.access

import android.view.accessibility.AccessibilityEvent

/** P2: dispara scripts quando um texto/ID de botão aparece. Implementado em M5. */
object Triggers {

    fun attach(service: TapService) = Unit

    fun detach() = Unit

    fun onEvent(event: AccessibilityEvent?) = Unit
}
