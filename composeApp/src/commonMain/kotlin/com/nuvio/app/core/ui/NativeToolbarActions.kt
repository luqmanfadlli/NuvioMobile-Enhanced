package com.nuvio.app.core.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState

class NativeToolbarAction(
    val id: String,
    val systemImage: String,
    val label: String,
)

object NativeToolbarActions {
    private class Registration(
        val actions: List<NativeToolbarAction>,
        val onAction: (String) -> Unit,
    )

    private val registrations = mutableMapOf<Any, Registration>()
    private val listeners = mutableListOf<() -> Unit>()

    fun actionsFor(owner: Any): List<NativeToolbarAction> = registrations[owner]?.actions.orEmpty()

    fun perform(owner: Any, actionId: String) {
        val registration = registrations[owner]
        com.nuvio.app.core.logging.InAppLogger.info(
            "NativeToolbar",
            "perform action=$actionId owner=$owner registered=${registration != null} owners=${registrations.keys}",
        )
        registration?.onAction?.invoke(actionId)
    }

    fun addListener(listener: () -> Unit) {
        listeners += listener
    }

    internal fun register(owner: Any, actions: List<NativeToolbarAction>, onAction: (String) -> Unit): Any {
        val registration = Registration(actions, onAction)
        registrations[owner] = registration
        com.nuvio.app.core.logging.InAppLogger.info("NativeToolbar", "register owner=$owner actions=${actions.map { it.id }}")
        notifyListeners()
        return registration
    }

    internal fun unregister(owner: Any, token: Any) {
        if (registrations[owner] !== token) return
        registrations.remove(owner)
        com.nuvio.app.core.logging.InAppLogger.info("NativeToolbar", "unregister owner=$owner")
        notifyListeners()
    }

    private fun notifyListeners() {
        listeners.toList().forEach { it() }
    }
}

@Composable
internal fun NativeToolbarActionsEffect(
    owner: Any?,
    actions: List<NativeToolbarAction>,
    onAction: (String) -> Unit,
) {
    if (owner == null) return
    val latestOnAction by rememberUpdatedState(onAction)
    val signature = actions.map { Triple(it.id, it.systemImage, it.label) }
    DisposableEffect(owner, signature) {
        val token = NativeToolbarActions.register(owner, actions) { latestOnAction(it) }
        onDispose { NativeToolbarActions.unregister(owner, token) }
    }
}
