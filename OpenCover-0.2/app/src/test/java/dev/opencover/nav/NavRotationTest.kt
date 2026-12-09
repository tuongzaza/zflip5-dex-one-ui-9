package dev.opencover.nav

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class NavRotationTest {
    // A swipe towards the cover's top is "up" whatever way the screen is turned.
    @Test fun swipeUpIsUpInEveryRotation() {
        assertEquals(-50f, toNatural(0f, -50f, 0).second)
        assertEquals(-50f, toNatural(-50f, 0f, 1).second) // bar on the right: up is leftwards on screen
        assertEquals(-50f, toNatural(0f, 50f, 2).second)
        assertEquals(-50f, toNatural(50f, 0f, 3).second)
    }

    // The cover's left end of the bar, at rotation 1 the bar is a 66x748 strip whose bottom is that end.
    @Test fun barPointsAlongTheBar() {
        assertEquals(10f to 5f, barPoint(10f, 5f, 748, 66, 0))
        assertEquals(10f to 5f, barPoint(5f, 738f, 66, 748, 1))
        assertEquals(10f to 5f, barPoint(738f, 61f, 748, 66, 2))
        assertEquals(10f to 5f, barPoint(61f, 10f, 66, 748, 3))
    }

    // The left Back strip of a 748x720 cover (x 0..30) sits along the screen's bottom edge at rotation 1.
    @Test fun edgeStripsFollowTheCover() {
        assertArrayEquals(intArrayOf(0, 100, 30, 654), naturalToScreen(0, 100, 30, 654, 748, 720, 0))
        assertArrayEquals(intArrayOf(100, 718, 654, 748), naturalToScreen(0, 100, 30, 654, 748, 720, 1))
        assertArrayEquals(intArrayOf(66, 0, 620, 30), naturalToScreen(0, 100, 30, 654, 748, 720, 3))
    }

    // Samsung's button bar turns with the cover; its gesture bar stays on the screen's bottom.
    @Test fun barSides() {
        assertEquals(0, barSide(0, 654, 748, 720, 748, 720)) // bottom
        assertEquals(1, barSide(654, 0, 720, 748, 720, 748)) // right
        assertEquals(0, barSide(0, 682, 720, 748, 720, 748)) // gesture bar at 90 degrees: still the bottom
        assertEquals(3, barSide(0, 0, 66, 748, 720, 748)) // left
    }

    @Test fun centeredGestureStripClearsTheCameraInEveryRotation() {
        val nativeCutout = NavCutout(379, 654, 748, 720)
        for (rotation in 0..3) {
            val (l, t, r, b) = naturalToScreen(nativeCutout.left, nativeCutout.top, nativeCutout.right, nativeCutout.bottom,
                748, 720, rotation)
            val (width, height) = if (rotation % 2 == 0) 748 to 720 else 720 to 748
            val stripLeft = (width * 0.34f).toInt()
            val stripRight = (width * 0.78f).toInt() // including the keyboard chevron
            assertEquals(if (rotation == 0) 654 else height,
                gestureStripBottom(height, 66, stripLeft, stripRight, listOf(NavCutout(l, t, r, b))))
        }
    }

    @Test fun gestureStripDoesNotLiftForACutoutNextToIt() {
        assertEquals(720, gestureStripBottom(720, 66, 254, 493, listOf(NavCutout(0, 654, 150, 720))))
    }

    @Test fun visibleHandleStaysNearTheSafeBottomOfTheSwipeTarget() {
        val handleY = gestureHandleY(66, 2.125f, 0f)
        assertEquals(55.75f, handleY, 0.01f)
        assertEquals(643.75f, 654 - 66 + handleY, 0.01f)
        assertEquals(709.75f, 720 - 66 + handleY, 0.01f)
        assertEquals(51.94f, gestureHandleY(66, 2.125f, 14.52f), 0.01f)
    }
}
