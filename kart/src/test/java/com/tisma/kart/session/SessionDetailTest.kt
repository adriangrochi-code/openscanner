package com.tisma.kart.session

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SessionDetailTest {
    private fun lap(n: Int, ms: Long, s1: Long?, s2: Long?, s3: Long?) = LapRow(n, 0, ms * 1_000_000, ms, s1, s2, s3)

    @Test fun idealEsLaSumaDeLosMejoresSectores() {
        val laps = listOf(
            lap(1, 50_000, 16_000, 17_000, 17_000),
            lap(2, 49_000, 16_500, 16_200, 16_300),
            lap(3, 49_500, 15_900, 16_800, 16_800),
        )
        assertEquals(15_900L + 16_200 + 16_300, idealLapMs(laps))
    }

    @Test fun idealNuncaMayorQueLaMejorYSinSectoresNull() {
        // Una vuelta sin sectores no aporta a la ideal, pero la mejor vuelta la acota.
        val laps = listOf(lap(1, 40_000, null, null, null), lap(2, 49_000, 16_500, 16_200, 16_300))
        assertEquals(40_000L, idealLapMs(laps))
        assertNull(idealLapMs(listOf(lap(1, 40_000, null, null, null))))
        assertNull(idealLapMs(emptyList()))
    }

    @Test fun detalleMarcaLaMejorVueltaYLosMejoresSectores() {
        val d = sessionDetailOf(
            listOf(lap(1, 50_000, 16_000, 17_000, 17_000), lap(2, 49_000, 16_500, 16_200, 16_300)),
            emptyList(),
        )
        assertEquals(2, d.bestLapNumber)
        assertEquals(listOf(16_000L, 16_200L, 16_300L), d.bestSectorsMs)
        assertEquals(49_000L, d.bestLapMs)
        assertEquals(48_500L, d.idealLapMs)
        assertEquals(2, d.laps.size)
    }

    @Test fun tablaDeAceleracionConElMejorDeCadaUmbral() {
        val rows = listOf(
            AccelRow(1, 10, 500, null, 80.0), AccelRow(1, 20, 1_100, null, 80.0),
            AccelRow(2, 10, 450, 0.5, 90.0), AccelRow(2, 20, 1_200, 0.5, 90.0), AccelRow(2, 30, 1_900, 0.5, 90.0),
        )
        val d = sessionDetailOf(emptyList(), rows)
        assertEquals(listOf(10 to 450L, 20 to 1_100L, 30 to 1_900L), d.accelBest)
        assertNull(d.bestLapNumber)
        assertNull(d.idealLapMs)
        assertEquals(listOf(null, null, null), d.bestSectorsMs)
    }

    @Test fun renglonDeVueltasDeLaLista() {
        assertNull(lapsSummaryText(0, null, null))
        assertEquals("1 vuelta · mejor 1:01.005", lapsSummaryText(1, 61_005, null))
        assertEquals("12 vueltas · mejor 0:48.312 · ideal 0:47.906", lapsSummaryText(12, 48_312, 47_906))
    }

    @Test fun textoDeUmbralDeAceleracion() {
        assertEquals("0-100" to "6.84 s", accelRowText(100 to 6_840))
    }
}
