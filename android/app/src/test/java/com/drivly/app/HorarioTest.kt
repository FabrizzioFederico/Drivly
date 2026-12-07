package com.drivly.app

import com.drivly.app.ui.buscar.Horario
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.OffsetDateTime
import java.time.ZoneOffset

/** "Llego 20:45" se pone al día solo mientras la app sigue abierta. */
class HorarioTest {
    private fun a(h: Int, m: Int) = OffsetDateTime.of(2026, 12, 7, h, m, 0, 0, ZoneOffset.ofHours(-3))

    @Test
    fun redondeaAlProximoCuartoDeHora() {
        assertEquals(a(20, 45), Horario.desdeAhora(3, a(20, 31)).inicio)
        assertEquals(a(20, 45), Horario.desdeAhora(3, a(20, 45)).inicio)
        assertEquals(a(21, 0), Horario.desdeAhora(3, a(20, 46)).inicio)
    }

    @Test
    fun sinHoraElegidaSigueAAhoraYConservaDuracionYModalidad() {
        val abierto = Horario(a(20, 45), horas = 2, modalidad = "HORA")
        assertNull(abierto.actualizado(horaElegida = false, ahora = a(20, 40)))  // sigue siendo la próxima
        val nuevo = abierto.actualizado(horaElegida = false, ahora = a(20, 50))!!
        assertEquals(a(21, 0), nuevo.inicio)
        assertEquals(2, nuevo.horas)
        assertEquals(a(23, 0), nuevo.fin)
        assertEquals("MENSUAL", Horario(a(20, 45), 3, "MENSUAL").actualizado(false, a(21, 10))!!.modalidad)
    }

    @Test
    fun horaElegidaSeRespetaHastaQueQuedaEnElPasado() {
        val elegido = Horario(a(22, 0), horas = 3)
        assertNull(elegido.actualizado(horaElegida = true, ahora = a(21, 0)))
        assertNull(elegido.actualizado(horaElegida = true, ahora = a(22, 0)))   // justo a la hora todavía sirve
        assertEquals(a(22, 15), elegido.actualizado(horaElegida = true, ahora = a(22, 5))!!.inicio)
    }
}
