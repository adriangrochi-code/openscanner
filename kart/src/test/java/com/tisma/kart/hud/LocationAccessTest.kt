package com.tisma.kart.hud

import org.junit.Assert.assertEquals
import org.junit.Test

class LocationAccessTest {
    @Test fun precisaEsGps() = assertEquals(LocationAccess.PRECISE, locationAccess(fine = true, coarse = true))

    /** «Aproximada» no alcanza: GnssSource necesita la precisa; la grilla no puede decir «GPS listo». */
    @Test fun aproximadaNoEsGps() = assertEquals(LocationAccess.APPROXIMATE, locationAccess(fine = false, coarse = true))

    @Test fun sinPermiso() = assertEquals(LocationAccess.NONE, locationAccess(fine = false, coarse = false))
}
