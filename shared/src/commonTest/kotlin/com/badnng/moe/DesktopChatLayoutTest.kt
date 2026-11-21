package com.badnng.moe

import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DesktopChatLayoutTest {
    @Test fun slimWindowsUseTheWholeWidthForOnePaneAndReachFoldersWithoutTheRail() {
        val layout = desktopChatLayout(380.dp, 796.dp)
        assertFalse(layout.threeColumns)
        assertFalse(layout.showRail)
        assertTrue(layout.compact)
        assertFalse(desktopChatLayout(415.dp, 796.dp).showRail)
        assertTrue(desktopChatLayout(416.dp, 796.dp).showRail)
    }

    @Test fun defaultWindowKeepsMostOfItsWidthForTheConversation() {
        val layout = desktopChatLayout(1160.dp, 796.dp)
        assertTrue(layout.compact)
        assertTrue(layout.threeColumns)
        val leftWidth = layout.railWidth + layout.listWidth + WorkspaceColumnGap
        assertEquals(420.dp, leftWidth)
        assertTrue(1160.dp - leftWidth - WorkspaceColumnGap * 3 >= 700.dp)
    }

    @Test fun designSizeRetainsTheReferenceAndLargerWindowsDoNotEnlargeControls() {
        val reference = desktopChatLayout(1494.dp, 949.dp)
        assertEquals(72.dp, reference.railWidth)
        assertEquals(340.dp, reference.listWidth)
        assertFalse(reference.compact)
        assertEquals(reference, desktopChatLayout(1920.dp, 1036.dp))
    }

    @Test fun smallWindowsRetainReadableColumnsAndSwitchToSinglePaneBelowTheBreakpoint() {
        val smallestWide = desktopChatLayout(784.dp, 700.dp)
        assertTrue(smallestWide.threeColumns)
        assertEquals(72.dp, smallestWide.railWidth)
        val fitted = constrainedChatListWidth(smallestWide.listWidth, maximumChatListWidth(784.dp, 72.dp, 0.dp))
        assertEquals(320.dp, fitted)
        assertEquals(360.dp, 784.dp - smallestWide.railWidth - fitted - WorkspaceColumnGap * 4)
        assertFalse(desktopChatLayout(783.dp, 700.dp).threeColumns)
        assertFalse(desktopChatLayout(780.dp, 556.dp).threeColumns)
    }

    @Test fun shortWideWindowsUseCompactSpacingWithoutChangingColumnProportions() {
        val layout = desktopChatLayout(1494.dp, 700.dp)
        assertTrue(layout.compact)
        assertEquals(72.dp, layout.railWidth)
        assertEquals(340.dp, layout.listWidth)
    }
}
