package com.movify.backend.servicios;

import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.movify.backend.comun.ActorBd;
import com.movify.backend.comun.ReglaNegocioException;
import com.movify.backend.seguridad.VigilanciaSeguridad;

/**
 * Límite de intentos de los códigos de 4 números de un servicio: el PIN del viaje (abordaje) y el código de
 * entrega de la encomienda. Con 4 números hay 10.000 combinaciones: sin límite se podrían adivinar.
 *
 *   errores 3, 6, 9 y 12 → esperar 2, 4, 8 y 16 minutos (cada tanda espera el doble que la anterior)
 *   error 15             → la cuenta queda bloqueada (solo el admin la desbloquea)
 *
 * El error se lanza dentro de la transacción del cambio de estado, que se deshace: por eso la cuenta se guarda
 * DESPUÉS de que esa transacción termina, en una transacción propia (y sin pelear por los bloqueos de filas
 * que la otra tenía tomados).
 */
@Service
public class IntentosCodigo {

    private static final Logger log = LoggerFactory.getLogger(IntentosCodigo.class);

    public static final String ABORDAJE = "abordaje";
    public static final String ENTREGA = "entrega";
    /** Errores seguidos antes de cada espera. */
    static final int POR_TANDA = 3;
    /** Al llegar a estos errores se bloquea la cuenta. */
    static final int MAXIMO = 15;
    static final int MINUTOS_PRIMERA_ESPERA = 2;

    private final JdbcTemplate db;
    private final ActorBd actor;
    private final VigilanciaSeguridad vigilancia;
    private final TransactionTemplate aparte;

    public IntentosCodigo(JdbcTemplate db, ActorBd actor, VigilanciaSeguridad vigilancia, PlatformTransactionManager tm) {
        this.db = db;
        this.actor = actor;
        this.vigilancia = vigilancia;
        this.aparte = new TransactionTemplate(tm);
        this.aparte.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    /** Minutos que hay que esperar después de este número de errores (0 = puede seguir intentando). */
    static int minutosEspera(int fallos) {
        if (fallos <= 0 || fallos >= MAXIMO || fallos % POR_TANDA != 0) return 0;
        return MINUTOS_PRIMERA_ESPERA << (fallos / POR_TANDA - 1);
    }

    /** Antes de comparar el código: si le toca esperar, 429 con cuánto le falta. */
    public void exigirPuedeIntentar(Long servicioId, Long usuarioId, String tipo) {
        List<Integer> segundos = db.queryForList("""
                SELECT ceil(extract(epoch FROM espera_hasta - now()))::int FROM intentos_codigo_servicio
                WHERE servicio_id = ? AND usuario_id = ? AND tipo = ? AND espera_hasta > now()
                """, Integer.class, servicioId, usuarioId, tipo);
        if (!segundos.isEmpty()) {
            throw new ReglaNegocioException(429, "Escribiste mal el código varias veces. Podrás intentarlo de nuevo en "
                    + tiempo(segundos.get(0)) + ".");
        }
    }

    /**
     * El código no coincidió: cuenta el error y devuelve el error que hay que lanzar, que explica qué pasa ahora
     * (cuántos intentos le quedan, cuánto debe esperar o que la cuenta quedó bloqueada).
     */
    public ReglaNegocioException fallo(Long servicioId, Long usuarioId, String tipo, String mensaje) {
        int previos = db.queryForList(
                "SELECT fallos FROM intentos_codigo_servicio WHERE servicio_id = ? AND usuario_id = ? AND tipo = ?",
                Integer.class, servicioId, usuarioId, tipo).stream().findFirst().orElse(0);
        int fallos = previos + 1;
        int espera = minutosEspera(fallos);
        boolean bloquear = fallos >= MAXIMO;
        alTerminar(() -> aparte.executeWithoutResult(t -> guardar(servicioId, usuarioId, tipo, espera, bloquear)));

        if (bloquear) {
            return new ReglaNegocioException(403, "Escribiste mal el código " + MAXIMO
                    + " veces. Por seguridad bloqueamos tu cuenta: comunícate con soporte de MoviFY.");
        }
        if (espera > 0) {
            return new ReglaNegocioException(429, mensaje + " Escribiste mal el código " + fallos
                    + " veces: espera " + espera + " minutos para volver a intentarlo.");
        }
        int quedan = POR_TANDA - fallos % POR_TANDA;
        return new ReglaNegocioException(400, mensaje + (quedan == 1 ? " Te queda 1 intento" : " Te quedan " + quedan + " intentos")
                + " antes de tener que esperar.");
    }

    /** Código correcto: se borra la cuenta de errores de ese código (solo si el cambio se guarda). */
    public void acierto(Long servicioId, Long usuarioId, String tipo) {
        db.update("DELETE FROM intentos_codigo_servicio WHERE servicio_id = ? AND usuario_id = ? AND tipo = ?",
                servicioId, usuarioId, tipo);
    }

    private void guardar(Long servicioId, Long usuarioId, String tipo, int espera, boolean bloquear) {
        db.update("""
                INSERT INTO intentos_codigo_servicio (servicio_id, usuario_id, tipo, fallos, espera_hasta)
                VALUES (?, ?, ?, 1, CASE WHEN ? > 0 THEN now() + make_interval(mins => ?) END)
                ON CONFLICT (servicio_id, usuario_id, tipo) DO UPDATE
                   SET fallos = intentos_codigo_servicio.fallos + 1,
                       espera_hasta = COALESCE(EXCLUDED.espera_hasta, intentos_codigo_servicio.espera_hasta),
                       actualizado_en = now()
                """, servicioId, usuarioId, tipo, espera, espera);
        if (espera > 0) {
            vigilancia.registrar("codigo_servicio_espera", "", "servicio " + servicioId,
                    "usuario=" + usuarioId + " tipo=" + tipo + " espera=" + espera + "min");
        }
        if (!bloquear) return;
        actor.declarar(null, ActorBd.SISTEMA);
        int n = db.update("UPDATE usuarios SET estado = 'bloqueado', motivo_bloqueo = ? WHERE id = ? AND estado = 'activo'",
                "Escribió mal " + MAXIMO + " veces el código " + (ABORDAJE.equals(tipo) ? "del viaje" : "de entrega")
                        + " del servicio " + servicioId,
                usuarioId);
        if (n == 0) return;
        db.update("UPDATE sesiones SET revocada_en = now() WHERE usuario_id = ? AND revocada_en IS NULL", usuarioId);
        db.update("UPDATE conductores SET disponible = false WHERE usuario_id = ? AND disponible", usuarioId);
        vigilancia.registrar("codigo_servicio_bloqueo", "", "servicio " + servicioId, "usuario=" + usuarioId + " tipo=" + tipo);
        log.warn("[SEGURIDAD] Usuario {} bloqueado: {} errores en el código {} del servicio {}", usuarioId, MAXIMO, tipo, servicioId);
    }

    /** Corre la acción cuando termine la transacción actual (se confirme o se deshaga), o enseguida si no hay. */
    private static void alTerminar(Runnable accion) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            accion.run();
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int estado) {
                try {
                    accion.run();
                } catch (RuntimeException e) {
                    log.error("No se pudo guardar el intento fallido de un código", e);
                }
            }
        });
    }

    private static String tiempo(int segundos) {
        if (segundos < 60) return segundos + " segundos";
        int min = (segundos + 59) / 60;
        return min == 1 ? "1 minuto" : min + " minutos";
    }
}
