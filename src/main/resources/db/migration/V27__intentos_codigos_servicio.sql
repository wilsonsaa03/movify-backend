-- ─────────────────────────────────────────────────────────────
--  V27: límite de intentos del PIN del viaje y del código de entrega de la encomienda.
--  Cada 3 errores el conductor espera (2, 4, 8 y 16 minutos); al error 15 se bloquea su cuenta.
--  La cuenta (IntentosCodigo.java) se lleva por servicio, persona y tipo de código.
-- ─────────────────────────────────────────────────────────────

CREATE TABLE intentos_codigo_servicio (
    servicio_id     BIGINT       NOT NULL REFERENCES servicios(id) ON DELETE CASCADE,
    usuario_id      BIGINT       NOT NULL REFERENCES usuarios(id) ON DELETE CASCADE,
    tipo            VARCHAR(20)  NOT NULL CHECK (tipo IN ('abordaje', 'entrega')),
    fallos          SMALLINT     NOT NULL DEFAULT 0 CHECK (fallos >= 0),
    espera_hasta    TIMESTAMPTZ,
    actualizado_en  TIMESTAMPTZ  NOT NULL DEFAULT now(),
    PRIMARY KEY (servicio_id, usuario_id, tipo)
);
CREATE INDEX ix_intentos_codigo_usuario ON intentos_codigo_servicio (usuario_id);

COMMENT ON TABLE intentos_codigo_servicio IS
    'Errores al escribir el PIN del viaje (abordaje) o el código de entrega de la encomienda (entrega).';

-- El sistema puede bloquear una cuenta (antes solo el admin): al error 15 de un código del servicio.
-- Para desbloquearla sigue siendo el admin (activo ← bloqueado solo con actor admin).
INSERT INTO transiciones_estado (ambito, estado_origen, estado_destino, actor)
VALUES ('usuario', 'activo', 'bloqueado', 'sistema')
ON CONFLICT DO NOTHING;
