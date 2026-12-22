package com.movify.backend.servicios;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

/** Esperas del PIN del viaje y del código de entrega: cada 3 errores el doble, al 15 se bloquea. */
class IntentosCodigoTest {

    @Test
    void cadaTresErroresEsperaElDoble() {
        assertEquals(0, IntentosCodigo.minutosEspera(1));
        assertEquals(0, IntentosCodigo.minutosEspera(2));
        assertEquals(2, IntentosCodigo.minutosEspera(3));
        assertEquals(0, IntentosCodigo.minutosEspera(4));
        assertEquals(4, IntentosCodigo.minutosEspera(6));
        assertEquals(8, IntentosCodigo.minutosEspera(9));
        assertEquals(16, IntentosCodigo.minutosEspera(12));
    }

    @Test
    void alQuinceNoEsperaPorqueSeBloquea() {
        assertEquals(15, IntentosCodigo.MAXIMO);
        assertEquals(0, IntentosCodigo.minutosEspera(15));
        assertEquals(0, IntentosCodigo.minutosEspera(0));
    }
}
