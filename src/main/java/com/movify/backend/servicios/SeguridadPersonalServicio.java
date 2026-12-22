package com.movify.backend.servicios;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.movify.backend.autenticacion.sms.SmsEnviador;
import com.movify.backend.comun.AccesoDenegadoException;
import com.movify.backend.comun.ActorBd;
import com.movify.backend.comun.Datos;
import com.movify.backend.comun.DespuesDelCommit;
import com.movify.backend.comun.RecursoNoEncontradoException;
import com.movify.backend.comun.Roles;
import com.movify.backend.seguridad.SesionActual;

/** Botón SOS y PQRS (peticiones, quejas, reclamos y sugerencias) del cliente y del conductor. */
@Service
public class SeguridadPersonalServicio {

    private static final Logger log = LoggerFactory.getLogger(SeguridadPersonalServicio.class);
    /** Varias alertas seguidas de la misma persona: los contactos reciben un solo SMS en este lapso. */
    static final int MINUTOS_ENTRE_SMS_SOS = 10;

    private final JdbcTemplate db;
    private final SesionActual sesion;
    private final ActorBd actor;
    private final SmsEnviador sms;

    public SeguridadPersonalServicio(JdbcTemplate db, SesionActual sesion, ActorBd actor, SmsEnviador sms) {
        this.db = db;
        this.sesion = sesion;
        this.actor = actor;
        this.sms = sms;
    }

    // ───────────── SOS ─────────────

    @Transactional
    public Long activarSos(Long servicioId, Double lat, Double lng) {
        Long yo = sesion.usuarioId();
        if (servicioId != null) {
            Map<String, Object> s = db.queryForList("SELECT cliente_id, conductor_id FROM servicios WHERE id = ?", servicioId)
                    .stream().findFirst().orElseThrow(() -> new RecursoNoEncontradoException("Servicio no encontrado"));
            if (!Objects.equals(Datos.aLong(s.get("cliente_id")), yo) && !Objects.equals(Datos.aLong(s.get("conductor_id")), yo)) {
                throw new AccesoDenegadoException("Ese servicio no es tuyo");
            }
        }
        declararActor(yo);
        // Soporte la ve en el panel (alarma de SOS); los contactos de emergencia reciben un SMS con la ubicación
        Long id = db.queryForObject("""
                INSERT INTO alertas_sos (usuario_id, servicio_id, lat, lng) VALUES (?, ?, ?, ?) RETURNING id
                """, Long.class, yo, servicioId, lat, lng);
        if (avisaContactos(id, yo)) {
            String texto = "MoviFY: " + primerNombre(yo) + " activo el boton SOS"
                    + ubicacionTexto(yo, servicioId, lat, lng)
                    + ". MoviFY ya fue avisado. Si no te responde, llama al 123.";
            enviarAContactos(yo, texto, id);
        }
        return id;
    }

    /**
     * true si los contactos deben recibir el SMS de esta alerta: no si la misma persona ya mandó otra en los
     * últimos minutos (así varios toques seguidos no les llenan el celular de mensajes).
     */
    private boolean avisaContactos(Long alertaId, Long yo) {
        return !Boolean.TRUE.equals(db.queryForObject("""
                SELECT EXISTS (SELECT 1 FROM alertas_sos a, alertas_sos b
                                WHERE b.id = ? AND a.usuario_id = ? AND a.id < b.id
                                  AND a.creado_en > b.creado_en - make_interval(mins => ?))
                """, Boolean.class, alertaId, yo, MINUTOS_ENTRE_SMS_SOS));
    }

    /** Ubicación de la alerta; si el celular no la mandó, la última conocida del vehículo del viaje o del conductor. */
    private String ubicacionTexto(Long yo, Long servicioId, Double lat, Double lng) {
        if (lat == null || lng == null) {
            Map<String, Object> u = db.queryForList("""
                    SELECT ub.lat, ub.lng FROM ubicacion_conductores ub
                    WHERE ub.conductor_id = COALESCE((SELECT conductor_id FROM servicios WHERE id = ?), ?)
                      AND ub.actualizado_en > now() - interval '15 minutes'
                    """, servicioId, yo).stream().findFirst().orElse(null);
            if (u == null) return "";
            lat = Datos.num(u.get("lat"));
            lng = Datos.num(u.get("lng"));
        }
        return String.format(Locale.US, ". Ubicacion: https://maps.google.com/?q=%.5f,%.5f", lat, lng);
    }

    /** ¿Algún contacto de emergencia puede recibir SMS? (los fijos no) */
    public boolean tengoContactosConCelular() {
        return Boolean.TRUE.equals(db.queryForObject(
                "SELECT EXISTS (SELECT 1 FROM contactos_emergencia WHERE usuario_id = ? AND telefono LIKE '+573%')",
                Boolean.class, sesion.usuarioId()));
    }

    private String primerNombre(Long usuarioId) {
        String n = db.queryForObject("SELECT split_part(trim(nombres), ' ', 1) FROM usuarios WHERE id = ?", String.class,
                usuarioId);
        return n == null || n.isBlank() ? "Un usuario de MoviFY" : n;
    }

    /** SMS a los contactos con celular (los fijos no reciben SMS), solo cuando la alerta ya quedó guardada. */
    private void enviarAContactos(Long yo, String texto, Long alertaId) {
        List<String> celulares = db.queryForList(
                "SELECT DISTINCT telefono FROM contactos_emergencia WHERE usuario_id = ? AND telefono LIKE '+573%'",
                String.class, yo);
        if (celulares.isEmpty()) return;
        DespuesDelCommit.ejecutar(() -> {
            for (String cel : celulares) {
                try {
                    sms.enviar(cel, texto);
                } catch (RuntimeException e) {
                    log.warn("No se pudo avisar a un contacto de emergencia de la alerta {}: {}", alertaId, e.getMessage());
                }
            }
            log.info("Alerta SOS {}: SMS a {} contacto(s) de emergencia", alertaId, celulares.size());
        });
    }

    @Transactional
    public void falsaAlarma(Long id) {
        Long yo = sesion.usuarioId();
        declararActor(yo);
        int n = db.update("UPDATE alertas_sos SET estado = 'falsa_alarma', atendida_en = now() WHERE id = ? AND usuario_id = ? AND estado = 'abierta'",
                id, yo);
        if (n == 0) throw new RecursoNoEncontradoException("No hay una alerta abierta con ese número");
        // Si a los contactos les llegó el SMS de esta alerta, se les avisa que todo está bien
        if (avisaContactos(id, yo)) {
            enviarAContactos(yo, "MoviFY: " + primerNombre(yo) + " cancelo la alerta SOS: fue sin querer. Todo esta bien.", id);
        }
    }

    // ───────────── PQRS ─────────────

    /** @return id y fecha_limite_respuesta del ticket creado. */
    public Map<String, Object> crearPqrs(String tipo, String asunto, String descripcion, Long servicioId) {
        Long yo = sesion.usuarioId();
        if (servicioId != null) {
            Boolean mio = db.queryForObject("SELECT EXISTS (SELECT 1 FROM servicios WHERE id = ? AND ? IN (cliente_id, conductor_id))",
                    Boolean.class, servicioId, yo);
            if (!Boolean.TRUE.equals(mio)) throw new AccesoDenegadoException("Ese servicio no es tuyo");
        }
        String prioridad = "incidente_seguridad".equals(tipo) ? "urgente" : "media";
        return db.queryForMap("""
                INSERT INTO tickets_soporte (usuario_id, servicio_id, tipo, asunto, descripcion, prioridad)
                VALUES (?, ?, ?, ?, ?, ?) RETURNING id, fecha_limite_respuesta
                """, yo, servicioId, tipo, asunto.trim(), descripcion.trim(), prioridad);
    }

    public List<Map<String, Object>> misPqrs() {
        return db.queryForList("""
                SELECT t.id, t.tipo, t.asunto, t.descripcion, t.estado, e.nombre AS estado_nombre, e.color AS estado_color,
                       t.respuesta, t.servicio_id, t.fecha_limite_respuesta, t.creado_en, t.resuelto_en
                FROM tickets_soporte t JOIN estados e ON e.ambito = 'ticket' AND e.codigo = t.estado
                WHERE t.usuario_id = ? ORDER BY t.creado_en DESC
                """, sesion.usuarioId());
    }

    /**
     * Un reporte propio con el viaje al que se refiere y la otra persona del viaje
     * (si quien reporta es el conductor, es el pasajero; si es el cliente, el conductor).
     */
    public Map<String, Object> miPqrs(Long id) {
        return db.queryForList("""
                SELECT t.id, t.tipo, t.asunto, t.estado, e.nombre AS estado_nombre,
                       t.servicio_id, t.fecha_limite_respuesta, t.creado_en,
                       COALESCE(s.valor_final, s.valor_estimado) AS valor,
                       COALESCE(s.finalizado_en, s.solicitado_en) AS fecha_viaje,
                       o.nombres AS otro_nombres, o.apellidos AS otro_apellidos
                FROM tickets_soporte t
                JOIN estados e ON e.ambito = 'ticket' AND e.codigo = t.estado
                LEFT JOIN servicios s ON s.id = t.servicio_id
                LEFT JOIN usuarios o ON o.id = CASE WHEN s.cliente_id = t.usuario_id THEN s.conductor_id ELSE s.cliente_id END
                WHERE t.id = ? AND t.usuario_id = ?
                """, id, sesion.usuarioId())
                .stream().findFirst().orElseThrow(() -> new RecursoNoEncontradoException("Reporte no encontrado"));
    }

    /** Si la respuesta le sirvió la cierra; si no, la reabre (resuelto → en_proceso). */
    @Transactional
    public void responderPqrs(Long id, boolean cerrar) {
        Long yo = sesion.usuarioId();
        declararActor(yo);
        int n = db.update("UPDATE tickets_soporte SET estado = ? WHERE id = ? AND usuario_id = ? AND estado = 'resuelto'",
                cerrar ? "cerrado" : "en_proceso", id, yo);
        if (n == 0) throw new RecursoNoEncontradoException("Esa PQRS no tiene una respuesta pendiente de tu parte");
    }

    private void declararActor(Long yo) {
        actor.declarar(yo, sesion.usuario().tieneRol(Roles.CONDUCTOR) ? ActorBd.CONDUCTOR : ActorBd.CLIENTE);
    }
}
