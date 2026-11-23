package com.badnng.moe

import com.badnng.moe.platform.DesktopPlatform

class JVMPlatform : Platform {
    override val name: String = "Java ${System.getProperty("java.version")}"
}

actual fun getPlatform(): Platform = JVMPlatform()

internal actual val desktopSupportsMinimizeShortcut: Boolean
    get() = DesktopPlatform.current.isWindows
