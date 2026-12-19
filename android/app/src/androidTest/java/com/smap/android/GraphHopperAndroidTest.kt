package com.smap.android

import com.graphhopper.routing.ev.SimpleBooleanEncodedValue
import com.graphhopper.util.EdgeIteratorState
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertThrows
import org.junit.Test

class GraphHopperAndroidTest {
    @Test
    fun androidCanInitializeEdgeFlagsAndRejectReservedNames() {
        // The first snap initializes this field on ART. JVM tests use java.compiler instead.
        assertNotNull(EdgeIteratorState.REVERSE_STATE)
        assertThrows(IllegalArgumentException::class.java) {
            SimpleBooleanEncodedValue("class")
        }
    }
}
