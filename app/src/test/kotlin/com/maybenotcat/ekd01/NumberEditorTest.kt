package com.maybenotcat.ekd01

import org.junit.Assert.*
import org.junit.Test

class NumberEditorTest {
    @Test fun decimalWheelSizesAreNotTruncatedAndCommaIsAccepted() {
        assertEquals(265, parseScaledNumber("26.5", 10, 50..350))
        assertEquals(265, parseScaledNumber("26,5", 10, 50..350))
        assertNull(parseScaledNumber("26.55", 10, 50..350))
        assertNull(parseScaledNumber("40", 10, 50..350))
        assertNull(parseScaledNumber("999999999999999999999", 10, 50..350))
        assertEquals(2500, parseScaledNumber("25", 100, 100..9900))
        assertNull(parseScaledNumber("55", 1, 50..1000, step = 10))
        assertEquals(60, parseScaledNumber("60", 1, 50..1000, step = 10))
    }
}
