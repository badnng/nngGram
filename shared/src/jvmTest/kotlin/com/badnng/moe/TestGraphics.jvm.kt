package com.badnng.moe

import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.platform.registerSkikoComposeImplementation

@OptIn(InternalComposeUiApi::class)
internal actual fun prepareTestGraphics() = registerSkikoComposeImplementation()
