package com.anpaiss.boschdata

import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Locale

class ImperialTest {

    private val riding = BikeState(connected = true, boardLinked = true, speedKmh = 32.2, odometerM = 1_609_344L)

    private fun face(kind: BikeFieldDataType.Kind, s: BikeState) =
        BikeFieldDataType("t", kind.name, kind, MutableStateFlow(s), MutableStateFlow(null)).render(s)

    @Test fun milesAndMph() {
        Locale.setDefault(Locale.US)
        val sp = face(BikeFieldDataType.Kind.SPEED, riding.copy(imperial = true))
        assertEquals("20.0", sp.value); assertEquals("mph", sp.sub)
        val od = face(BikeFieldDataType.Kind.ODOMETER, riding.copy(imperial = true))
        assertEquals("1000.0", od.value); assertEquals("mi", od.sub)
        assertEquals("km/h", face(BikeFieldDataType.Kind.SPEED, riding).sub)
        assertEquals("1609.3", face(BikeFieldDataType.Kind.ODOMETER, riding).value)
    }

    @Test fun theUnitSurvivesAForget() {
        assertEquals(true, riding.copy(imperial = true).cleared().imperial)
    }
}
