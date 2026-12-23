package com.advguard.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GeoidTest {

    @Test fun `bate certo com os valores de referencia do EGM96`() {
        // Pontos de teste publicados com o programa oficial da NGA.
        val expected = listOf(
            Triple(38.6281550, 269.7791550, -31.628),
            Triple(-14.6212170, 305.0211140, -2.969),
            Triple(46.8743190, 102.4487290, -43.575),
            Triple(-23.6174460, 133.8747120, 15.871),
            Triple(38.6254730, 359.9995000, 50.066),
            Triple(-0.4667440, 0.0023000, 17.329),
        )
        for ((lat, lon, n) in expected) assertEquals("$lat, $lon", n, Geoid.undulation(lat, lon), 0.1)
    }

    @Test fun `longitude negativa e a mesma que a positiva`() {
        assertEquals(Geoid.undulation(41.15, 351.33), Geoid.undulation(41.15, -8.67), 1e-6)
        assertEquals(Geoid.undulation(10.0, 180.0), Geoid.undulation(10.0, -180.0), 1e-6)
    }

    @Test fun `aguenta os polos`() {
        assertEquals(13.6, Geoid.undulation(90.0, 0.0), 0.2)
        assertEquals(-29.5, Geoid.undulation(-90.0, 0.0), 0.2)
    }

    @Test fun `na praia do Porto da zero em vez de 55`() {
        val p = TrackPoint(1L, 41.15, -8.67, 55.5, null, null)
        assertEquals(0.0, p.atSeaLevel().alt!!, 0.1)
        assertNull(p.copy(alt = null).atSeaLevel().alt)
    }

    @Test fun `so as voltas gravadas pela app sao corrigidas, os GPX importados nao`() {
        assertEquals(true, TrackStore.hasGpsAltitude("20261212_101500"))
        assertEquals(true, TrackStore.hasGpsAltitude("rel_20261219_101500"))
        assertEquals(false, TrackStore.hasGpsAltitude("imp_20261212_101500"))
    }
}
