package com.movify.backend.servicios.simulacion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import java.util.List;

import org.junit.jupiter.api.Test;

/**
 * Perfil de velocidad de la simulación: arranca suave, frena en los giros y al llegar, y siempre termina en el
 * último punto de la ruta. Sin base de datos.
 */
class PerfilVelocidadTest {

    // Ruta en "L": ~445 m al este, giro de 90° a la izquierda y ~445 m al norte
    private static final RutaSimulada L = new RutaSimulada(List.of(
            new double[] { 3.880, -77.034 }, new double[] { 3.880, -77.030 }, new double[] { 3.884, -77.030 }));
    // Recta de ~890 m (sin giros)
    private static final RutaSimulada RECTA = new RutaSimulada(List.of(new double[] { 3.880, -77.034 }, new double[] { 3.880, -77.026 }));

    @Test
    void arrancaSuaveVaACruceroYFrenaAlLlegar() {
        PerfilVelocidad p = new PerfilVelocidad(RECTA);
        assertThat(p.factorEn(0)).isCloseTo(0.2, within(1e-9));
        assertThat(p.factorEn(20)).isBetween(0.5, 0.7);
        assertThat(p.factorEn(400)).isEqualTo(1.0);
        assertThat(p.factorEn(RECTA.largo())).isCloseTo(0.15, within(1e-9));
    }

    @Test
    void frenaEnElGiroYSoloAlli() {
        PerfilVelocidad p = new PerfilVelocidad(L);
        double esquina = L.acumuladoEn(1);
        assertThat(p.factorEn(esquina)).isCloseTo(0.4, within(0.04)); // giro de 90° (muestras cada 2 m)
        assertThat(p.factorEn(esquina - 20)).isBetween(0.6, 0.9);
        assertThat(p.factorEn(esquina - 100)).isEqualTo(1.0);
        assertThat(p.factorEn(esquina + 100)).isEqualTo(1.0);
    }

    @Test
    void virtualYRealSonInversos() {
        PerfilVelocidad p = new PerfilVelocidad(L);
        assertThat(p.largoVirtual()).isGreaterThan(L.largo()); // frenar alarga el tiempo
        for (double s = 0; s <= L.largo(); s += 7.3) {
            assertThat(p.aReal(p.aVirtual(s))).isCloseTo(s, within(1e-6));
        }
        assertThat(p.aReal(p.largoVirtual() + 50)).isEqualTo(L.largo());
        assertThat(p.aReal(-5)).isZero();
    }

    @Test
    void elVehiculoAvanzaSiempreYLlegaAlPuntoFinal() {
        PerfilVelocidad p = new PerfilVelocidad(L);
        double kmh = 32;
        double anterior = -1;
        long t = 0;
        double s;
        do {
            double u = SimulacionViajes.recorridoEn(SimulacionViajes.CORRIENDO, 0, 0, kmh, p.largoVirtual(), t);
            s = p.aReal(u);
            assertThat(s).isGreaterThanOrEqualTo(anterior);
            anterior = s;
            t += 250;
        } while (s < L.largo() && t < 600_000);
        RutaSimulada.Posicion fin = L.en(s);
        assertThat(RutaSimulada.metros(new double[] { fin.lat(), fin.lng() }, L.vertice(2))).isLessThan(0.01);
        // Tarda más que a velocidad constante (arranca, gira y frena), pero no tanto
        double constante = L.largo() / (kmh / 3.6);
        assertThat(t / 1000.0).isBetween(constante * 1.05, constante * 1.6);
    }

    @Test
    void elTiempoQueVeLaGenteCuentaLoQueFrena() {
        PerfilVelocidad p = new PerfilVelocidad(L);
        var e = new SimulacionViajes.Estado(1, 2, "destino", "corriendo", 1, L.largo(), 0, 32, 32, L.en(0),
                p.factorEn(0), p.largoVirtual());
        assertThat(e.etaSegundos()).isCloseTo(p.largoVirtual() / (32 / 3.6), within(1e-6));
        assertThat(e.velocidadActualKmh()).isCloseTo(32 * 0.2, within(1e-9));
        assertThat(e.multiplicador()).isEqualTo(1.0);
        var doble = new SimulacionViajes.Estado(1, 2, "destino", "pausada", 1, L.largo(), 0, 64, 32, L.en(0), 1, 0);
        assertThat(doble.multiplicador()).isEqualTo(2.0);
        assertThat(doble.velocidadActualKmh()).isZero(); // en pausa
        // 4x = 95 km/h fijos, sea taxi (28) o moto (32): la app lo sigue viendo como "4x"
        var rapidoTaxi = new SimulacionViajes.Estado(1, 2, "destino", "pausada", 1, L.largo(), 0, 95, 28, L.en(0), 1, 0);
        var rapidoMoto = new SimulacionViajes.Estado(1, 2, "destino", "pausada", 1, L.largo(), 0, 95, 32, L.en(0), 1, 0);
        assertThat(rapidoTaxi.multiplicador()).isEqualTo(4.0);
        assertThat(rapidoMoto.multiplicador()).isEqualTo(4.0);
        assertThat(SimulacionViajes.VELOCIDAD_X4_KMH).isLessThanOrEqualTo(SimulacionViajes.VELOCIDAD_CONTROL_MAX_KMH);
    }

    @Test
    void giros() {
        assertThat(PerfilVelocidad.diferencia(350, 10)).isCloseTo(20, within(1e-9));
        assertThat(PerfilVelocidad.diferencia(90, 270)).isCloseTo(180, within(1e-9));
        assertThat(PerfilVelocidad.factorGiro(10)).isEqualTo(1);
        assertThat(PerfilVelocidad.factorGiro(45)).isEqualTo(0.6);
        assertThat(PerfilVelocidad.factorGiro(90)).isEqualTo(0.4);
        assertThat(PerfilVelocidad.factorGiro(170)).isEqualTo(0.3);
    }
}
