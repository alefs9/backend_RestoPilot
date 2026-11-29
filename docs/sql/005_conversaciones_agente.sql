BEGIN;

CREATE TABLE IF NOT EXISTS restopilot.agente_conversaciones (
    id uuid PRIMARY KEY,
    usuario_id bigint NOT NULL,
    rol varchar(20) NOT NULL,
    restaurante_id bigint,
    titulo varchar(100) NOT NULL,
    actualizado_en timestamptz NOT NULL,
    borrador text,
    borrador_en timestamptz,
    version bigint NOT NULL DEFAULT 0,
    confirmacion uuid,
    resumen_confirmacion text
);

CREATE INDEX IF NOT EXISTS agente_conversaciones_usuario_fecha
    ON restopilot.agente_conversaciones (usuario_id, actualizado_en DESC);
CREATE INDEX IF NOT EXISTS agente_conversaciones_fecha
    ON restopilot.agente_conversaciones (actualizado_en);

CREATE TABLE IF NOT EXISTS restopilot.agente_mensajes (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    conversacion_id uuid NOT NULL REFERENCES restopilot.agente_conversaciones(id) ON DELETE CASCADE,
    autor varchar(12) NOT NULL CHECK (autor IN ('usuario', 'asistente')),
    contenido text NOT NULL,
    creado_en timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS agente_mensajes_chat
    ON restopilot.agente_mensajes (conversacion_id, id);

CREATE TABLE IF NOT EXISTS restopilot.agente_confirmaciones (
    conversacion_id uuid NOT NULL REFERENCES restopilot.agente_conversaciones(id) ON DELETE CASCADE,
    id uuid NOT NULL,
    resultado text NOT NULL,
    PRIMARY KEY (conversacion_id, id)
);

ALTER TABLE restopilot.agente_conversaciones ENABLE ROW LEVEL SECURITY;
ALTER TABLE restopilot.agente_mensajes ENABLE ROW LEVEL SECURITY;
ALTER TABLE restopilot.agente_confirmaciones ENABLE ROW LEVEL SECURITY;
REVOKE ALL ON restopilot.agente_conversaciones, restopilot.agente_mensajes,
    restopilot.agente_confirmaciones FROM PUBLIC, anon, authenticated;

COMMIT;
