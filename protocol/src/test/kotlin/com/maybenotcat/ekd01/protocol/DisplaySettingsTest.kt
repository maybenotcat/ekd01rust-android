package com.maybenotcat.ekd01.protocol

import org.junit.Assert.*
import org.junit.Test

class DisplaySettingsTest {
    @Test fun actionsRequireExplicitConfirmationAndClockBounds() {
        val settings = DisplaySettings(0x01020304, emptyMap())
        assertArrayEquals(byteArrayOf(0, 1, 4, 3, 2, 1), settings.action(DisplayAction.RESET_TRIP))
        assertArrayEquals(byteArrayOf(4, 1, 4, 3, 2, 1, 23, 59), settings.action(DisplayAction.SET_CLOCK, 23, 59))
        assertThrows(IllegalArgumentException::class.java) { settings.action(DisplayAction.SET_CLOCK, 24, 0) }
    }
    @Test fun clockSyncIncludesSecondsAndHandlesMidnight() {
        val settings = DisplaySettings(0x01020304, emptyMap())
        assertArrayEquals(byteArrayOf(4, 1, 4, 3, 2, 1, 23, 59, 59), settings.setClock(java.time.LocalTime.MAX))
        assertArrayEquals(byteArrayOf(4, 1, 4, 3, 2, 1, 0, 0, 0), settings.setClock(java.time.LocalTime.MIDNIGHT))
    }
    @Test fun revisionAndValuesUseExplicitLittleEndian() {
        val settings = DisplaySettings.decode(byteArrayOf(4, 3, 2, 1, 1, 0, 2, 0, 5, 0, 0, 0))
        assertEquals(0x01020304L, settings.revision)
        assertEquals(5, settings.values[DisplaySetting.BRIGHTNESS])
        assertArrayEquals(byteArrayOf(4, 3, 2, 1, 2, 0, 3, 0, 0, 0), settings.write(DisplaySetting.BRIGHTNESS, 3))
    }
    @Test fun duplicateFieldsAndTruncationAreRejected() {
        assertThrows(IllegalArgumentException::class.java) { DisplaySettings.decode(byteArrayOf(1, 0, 0, 0, 1, 0)) }
        assertThrows(IllegalArgumentException::class.java) {
            DisplaySettings.decode(byteArrayOf(1, 0, 0, 0, 2, 0, 2, 0, 3, 0, 0, 0, 2, 0, 4, 0, 0, 0))
        }
    }
}
