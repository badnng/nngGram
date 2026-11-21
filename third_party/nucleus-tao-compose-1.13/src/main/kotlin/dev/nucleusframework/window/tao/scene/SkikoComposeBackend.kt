package dev.nucleusframework.window.tao.scene

import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.platform.registerSkikoComposeImplementation

/** Tao owns its scenes and must register the Compose graphics and text backends before using them. */
@OptIn(InternalComposeUiApi::class)
internal fun ensureSkikoComposeBackend() {
    registerSkikoComposeImplementation()
}
