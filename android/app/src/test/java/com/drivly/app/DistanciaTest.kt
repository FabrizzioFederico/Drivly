package com.drivly.app

import com.drivly.app.ui.distancia
import org.junit.Assert.assertEquals
import org.junit.Test

/** La búsqueda cubre toda CABA: las distancias largas se muestran en km. */
class DistanciaTest {
    @Test
    fun metrosHastaUnKilometro() {
        assertEquals("0 m", distancia(0))
        assertEquals("850 m", distancia(850))
    }

    @Test
    fun kilometrosConUnDecimalHastaDiez() {
        assertEquals("1,0 km", distancia(1000))
        assertEquals("3,2 km", distancia(3240))
    }

    @Test
    fun kilometrosRedondeadosDesdeDiez() {
        assertEquals("12 km", distancia(12_345))
        assertEquals("13 km", distancia(12_500))
    }
}
