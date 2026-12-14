package com.movify.backend.servicios.simulacion;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/**
 * De dónde sale la ruta de la etapa nueva. Caso real (domicilio): el domiciliario marcó "Llegué" y "Ya lo compré"
 * seguidos; el vehículo simulado iba a mitad de camino a la tienda y la ruta al destino salía de ahí, directo a la
 * casa, sin pasar por la tienda.
 */
class InicioEtapaTest {

    private static final double[] MITAD_DE_CAMINO = { 3.8800, -77.0300 };
    private static final double[] TIENDA = { 3.8851, -77.0251 };

    @Test
    void alDestinoSaleSiempreDesdeLaRecogidaAunqueElVehiculoNoHubieraLlegado() {
        assertThat(SimulacionViajes.inicioEtapa(SimulacionViajes.DESTINO, SimulacionViajes.RECOGIDA, MITAD_DE_CAMINO, TIENDA))
                .isEqualTo(TIENDA);
    }

    @Test
    void siCambiaElDestinoEnPleneViajeSigueDesdeDondeVa() {
        assertThat(SimulacionViajes.inicioEtapa(SimulacionViajes.DESTINO, SimulacionViajes.DESTINO, MITAD_DE_CAMINO, TIENDA))
                .isEqualTo(MITAD_DE_CAMINO);
    }

    @Test
    void sinRutaAnteriorSigueDesdeDondeVa() {
        assertThat(SimulacionViajes.inicioEtapa(SimulacionViajes.DESTINO, SimulacionViajes.RECOGIDA, MITAD_DE_CAMINO, null))
                .isEqualTo(MITAD_DE_CAMINO);
    }
}
