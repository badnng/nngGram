package com.badnng.moe

import com.badnng.moe.platform.DesktopPlatform

internal actual val desktopUsesCommandShortcuts: Boolean
    get() = DesktopPlatform.current.isMacOS
