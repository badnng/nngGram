package com.badnng.moe

import com.sun.jna.Library
import com.sun.jna.NativeLibrary

internal object LinuxX11ShmCompatibility {
    private const val RTLD_NOW = 0x2
    private const val RTLD_GLOBAL = 0x100

    // Keep the library in the global lookup scope through the life of the process.
    private var library: NativeLibrary? = null

    fun install() {
        if (!System.getProperty("os.name").startsWith("Linux") || System.getenv("DISPLAY").isNullOrBlank()) return
        if (library != null) return

        try {
            library = NativeLibrary.getInstance(
                "/nnggram/linux/libnnggram-mesa-x11-shm.so",
                mapOf(
                    Library.OPTION_OPEN_FLAGS to (RTLD_NOW or RTLD_GLOBAL),
                    Library.OPTION_CLASSLOADER to javaClass.classLoader,
                ),
            )
        } catch (error: UnsatisfiedLinkError) {
            System.err.println("nngGram: unable to load Linux X11 shared-memory compatibility: ${error.message}")
        }
    }
}
