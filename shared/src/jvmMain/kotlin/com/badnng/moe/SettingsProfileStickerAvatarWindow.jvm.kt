package com.badnng.moe

import androidx.compose.runtime.Composable
import com.badnng.moe.media.windowActivityAllowsAnimation

/** Mirrors the existing desktop playback host: a supplied Tao flow controls activity. */
@Composable
internal actual fun profileStickerAvatarWindowActive(): Boolean = windowActivityAllowsAnimation()
