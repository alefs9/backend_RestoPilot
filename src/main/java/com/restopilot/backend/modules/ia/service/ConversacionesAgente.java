package com.restopilot.backend.modules.ia.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.restopilot.backend.modules.ia.dto.ChatIAResponseDTO;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
@RequiredArgsConstructor
public class ConversacionesAgente {
    private static final String CHATS = "restopilot.agente_conversaciones";
    private static final String MENSAJES = "restopilot.agente_mensajes";
    private static final String CONFIRMACIONES = "restopilot.agente_confirmaciones";
    private static final String CUENTA = "usuario_id = ? AND rol = ? AND (rol = 'CLIENTE' OR restaurante_id IS NOT DISTINCT FROM ?)"
            + " AND actualizado_en > CURRENT_TIMESTAMP - INTERVAL '90 days'";

    private final JdbcTemplate jdbc;
    private final ObjectMapper json;

    public record Ambito(Long usuario, String rol, Long restaurante) {}
    public record Resumen(UUID id, String titulo, OffsetDateTime actualizadoEn) {}
    public record Mensaje(String usuario, ChatIAResponseDTO asistente) {}
    public record Conversacion(Resumen resumen, List<Mensaje> mensajes, UUID confirmacion, String resumenConfirmacion, Long restauranteId) {}
    record Estado(Resumen resumen, String borrador, UUID confirmacion, String resumenConfirmacion, long version, Long restauranteId) {}

    public List<Resumen> listar(Ambito ambito) {
        return jdbc.query("SELECT id, titulo, actualizado_en FROM " + CHATS + " WHERE " + CUENTA
                        + " ORDER BY actualizado_en DESC, id",
                (rs, row) -> new Resumen(rs.getObject(1, UUID.class), rs.getString(2),
                        rs.getObject(3, OffsetDateTime.class)), ambito.usuario(), ambito.rol(), ambito.restaurante());
    }

    @Transactional(readOnly = true, isolation = org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
    public Conversacion abrir(Ambito ambito, UUID id) {
        Estado estado = estado(ambito, id, false);
        var mensajes = jdbc.query("SELECT autor, contenido FROM " + MENSAJES
                        + " WHERE conversacion_id = ? ORDER BY id",
                (rs, row) -> rs.getString(1).equals("usuario") ? new Mensaje(rs.getString(2), null)
                        : new Mensaje(null, leer(rs.getString(2), ChatIAResponseDTO.class)), id);
        return new Conversacion(estado.resumen(), mensajes, estado.confirmacion(), estado.confirmacion() == null ? null : estado.resumenConfirmacion(), estado.restauranteId());
    }

    ChatIAResponseDTO respuestaDeConfirmacion(UUID id, String resumen) {
        return jdbc.query("SELECT contenido FROM " + MENSAJES
                        + " WHERE conversacion_id = ? AND autor = 'asistente'"
                        + " AND contenido::jsonb ->> 'mensaje' = ? ORDER BY id DESC LIMIT 1",
                (rs, row) -> leer(rs.getString(1), ChatIAResponseDTO.class), id, resumen)
                .stream().findFirst().orElseGet(() -> new ChatIAResponseDTO(ChatIAResponseDTO.Estado.ANSWER, resumen));
    }

    ChatIAResponseDTO.ComparacionChat ultimaComparacion(UUID id) {
        return jdbc.query("SELECT contenido FROM " + MENSAJES
                        + " WHERE conversacion_id = ? AND autor = 'asistente'"
                        + " AND contenido::jsonb ->> 'comparacion' IS NOT NULL ORDER BY id DESC LIMIT 1",
                (rs, row) -> leer(rs.getString(1), ChatIAResponseDTO.class), id).stream()
                .map(ChatIAResponseDTO::comparacion).findFirst().orElse(null);
    }

    /**
     * Tipo y rango inclusivo del último reporte válido de la conversación.
     * La consulta previa de {@link #estado} garantiza el aislamiento por usuario,
     * rol y restaurante antes de leer el historial.
     */
    public RangoReporte ultimoReporte(Ambito ambito, UUID id) {
        estado(ambito, id, false);
        return jdbc.query("SELECT contenido FROM " + MENSAJES
                        + " WHERE conversacion_id = ? AND autor = 'asistente'"
                        + " AND contenido::jsonb -> 'datos' ->> 'fechaInicio' IS NOT NULL"
                        + " AND contenido::jsonb -> 'datos' ->> 'fechaFin' IS NOT NULL"
                        + " ORDER BY id DESC LIMIT 1",
                (rs, row) -> leer(rs.getString(1), ChatIAResponseDTO.class), id).stream()
                .map(ChatIAResponseDTO::datos)
                .filter(datos -> datos != null && datos.fechaInicio() != null && datos.fechaFin() != null)
                .map(datos -> new RangoReporte(datos.fechaInicio(), datos.fechaFin(), datos.tipo()))
                .findFirst().orElse(null);
    }

    List<ChatIAResponseDTO.OpcionRestaurante> ultimasOpciones(UUID id) {
        return ultimoMensaje(id).map(ChatIAResponseDTO::restaurantes).orElseGet(List::of);
    }

    List<ChatIAResponseDTO.OpcionRestaurante> ultimaRecomendacion(UUID id) {
        return jdbc.query("SELECT contenido FROM " + MENSAJES
                        + " WHERE conversacion_id = ? AND autor = 'asistente'"
                        + " AND contenido::jsonb -> 'restaurantes' -> 0 ->> 'criterio' IS NOT NULL"
                        + " ORDER BY id DESC LIMIT 1",
                (rs, row) -> leer(rs.getString(1), ChatIAResponseDTO.class), id).stream()
                .map(ChatIAResponseDTO::restaurantes).findFirst().orElseGet(List::of);
    }

    List<ChatIAResponseDTO.OpcionHorario> ultimosHorarios(UUID id) {
        return ultimoMensaje(id).map(ChatIAResponseDTO::horarios).orElseGet(List::of);
    }

    List<ChatIAResponseDTO.PedidoChat> ultimosPedidos(UUID id) {
        return ultimoMensaje(id).map(ChatIAResponseDTO::pedidos).orElseGet(List::of);
    }

    List<ChatIAResponseDTO.ReservaChat> ultimasReservas(UUID id) {
        return ultimoMensaje(id).map(ChatIAResponseDTO::reservas).orElseGet(List::of);
    }

    List<ChatIAResponseDTO.PlatoChat> ultimosPlatos(UUID id) {
        return ultimoMensaje(id).map(ChatIAResponseDTO::platos).orElseGet(List::of);
    }

    Long reservaSeleccionada(UUID id) {
        return jdbc.query("SELECT contenido FROM " + MENSAJES
                        + " WHERE conversacion_id = ? AND autor = 'asistente'"
                        + " AND jsonb_path_exists(contenido::jsonb, '$.reservas[*] ? (@.seleccionada == true)')"
                        + " ORDER BY id DESC LIMIT 1",
                (rs, row) -> leer(rs.getString(1), ChatIAResponseDTO.class), id).stream()
                .flatMap(respuesta -> respuesta.reservas().stream()).filter(ChatIAResponseDTO.ReservaChat::seleccionada)
                .map(ChatIAResponseDTO.ReservaChat::id).findFirst().orElse(null);
    }

    Long pedidoSeleccionado(UUID id) {
        return jdbc.query("SELECT contenido FROM " + MENSAJES
                        + " WHERE conversacion_id = ? AND autor = 'asistente'"
                        + " AND contenido::jsonb ->> 'pedidoId' IS NOT NULL ORDER BY id DESC LIMIT 1",
                (rs, row) -> leer(rs.getString(1), ChatIAResponseDTO.class).pedidoId(), id)
                .stream().findFirst().orElse(null);
    }

    private java.util.Optional<ChatIAResponseDTO> ultimoMensaje(UUID id) {
        return jdbc.query("SELECT contenido FROM " + MENSAJES
                        + " WHERE conversacion_id = ? AND autor = 'asistente' ORDER BY id DESC LIMIT 1",
                (rs, row) -> leer(rs.getString(1), ChatIAResponseDTO.class), id).stream().findFirst();
    }

    @Transactional
    public void invalidarConfirmacion(Ambito ambito, UUID id, UUID confirmacion) {
        jdbc.update("UPDATE " + CHATS + " SET confirmacion = NULL, resumen_confirmacion = NULL, "
                + "version = version + 1 WHERE id = ? AND confirmacion = ? AND " + CUENTA,
                id, confirmacion, ambito.usuario(), ambito.rol(), ambito.restaurante());
    }

    public void eliminar(Ambito ambito, UUID id) {
        if (jdbc.update("DELETE FROM " + CHATS + " WHERE id = ? AND " + CUENTA,
                id, ambito.usuario(), ambito.rol(), ambito.restaurante()) == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Conversación no encontrada.");
        }
    }

    @Scheduled(cron = "0 15 3 * * *")
    public void purgar() {
        if (!disponible()) return;
        jdbc.update("DELETE FROM " + CHATS + " WHERE actualizado_en <= CURRENT_TIMESTAMP - INTERVAL '90 days'");
        jdbc.update("UPDATE " + CHATS + " SET borrador = NULL, borrador_en = NULL, confirmacion = NULL,"
                + " resumen_confirmacion = NULL, version = version + 1 WHERE borrador_en <= CURRENT_TIMESTAMP - INTERVAL '30 minutes'");
    }

    public boolean disponible() {
        return Boolean.TRUE.equals(jdbc.queryForObject(
                "SELECT to_regclass('restopilot.agente_conversaciones') IS NOT NULL", Boolean.class));
    }

    public Estado estado(Ambito ambito, UUID id, boolean bloquear) {
        return jdbc.query("SELECT id, titulo, actualizado_en, version,"
                        + " CASE WHEN borrador_en > CURRENT_TIMESTAMP - INTERVAL '30 minutes' THEN borrador END,"
                        + " CASE WHEN borrador_en > CURRENT_TIMESTAMP - INTERVAL '30 minutes' THEN confirmacion END, resumen_confirmacion, restaurante_id"
                        + " FROM " + CHATS + " WHERE id = ? AND " + CUENTA + (bloquear ? " FOR UPDATE" : ""),
                (rs, row) -> new Estado(new Resumen(rs.getObject(1, UUID.class), rs.getString(2),
                        rs.getObject(3, OffsetDateTime.class)), rs.getString(5), rs.getObject(6, UUID.class),
                        rs.getString(7), rs.getLong(4), rs.getObject(8, Long.class)), id, ambito.usuario(), ambito.rol(), ambito.restaurante()).stream()
                .findFirst().orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Conversación no encontrada."));
    }

    @Transactional
    public UUID guardar(Ambito ambito, Estado anterior, String mensaje, ChatIAResponseDTO respuesta,
                        String borrador, UUID confirmacion, boolean actualizarBorrador, Long restauranteSeleccionado) {
        UUID id;
        if (anterior == null) {
            id = UUID.randomUUID();
            String titulo = mensaje.codePoints().limit(75).collect(StringBuilder::new,
                    StringBuilder::appendCodePoint, StringBuilder::append).toString();
            jdbc.update("INSERT INTO " + CHATS + " (id, usuario_id, rol, restaurante_id, titulo, actualizado_en)"
                    + " VALUES (?, ?, ?, ?, ?, CURRENT_TIMESTAMP)", id, ambito.usuario(), ambito.rol(),
                    ambito.rol().equals("CLIENTE") ? restauranteSeleccionado : ambito.restaurante(), titulo);
        } else {
            id = anterior.resumen().id();
            if (estado(ambito, id, true).version() != anterior.version()) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "El chat cambió. Vuelve a abrirlo.");
            }
        }
        if (actualizarBorrador) actualizarBorrador(id, borrador, confirmacion, confirmacion == null ? null : respuesta.mensaje());
        else jdbc.update("UPDATE " + CHATS + " SET actualizado_en = CURRENT_TIMESTAMP,"
                + " version = version + 1 WHERE id = ?", id);
        if (anterior != null && ambito.rol().equals("CLIENTE") && restauranteSeleccionado != null) {
            jdbc.update("UPDATE " + CHATS + " SET restaurante_id = ? WHERE id = ?", restauranteSeleccionado, id);
        }
        guardarMensaje(id, "usuario", mensaje);
        guardarMensaje(id, "asistente", escribir(respuesta));
        return id;
    }

    @Transactional
    public ChatIAResponseDTO confirmar(Ambito ambito, UUID id, UUID confirmacion,
                                      java.util.function.Function<String, ChatIAResponseDTO> ejecutar) {
        return confirmar(ambito, id, confirmacion, ejecutar, (texto, respuesta) -> null);
    }

    @Transactional
    public ChatIAResponseDTO confirmar(Ambito ambito, UUID id, UUID confirmacion,
                                      java.util.function.Function<String, ChatIAResponseDTO> ejecutar,
                                      java.util.function.BiFunction<String, ChatIAResponseDTO, String> borradorRestante) {
        Estado estado = estado(ambito, id, true);
        var registrado = jdbc.query("SELECT resultado FROM " + CONFIRMACIONES
                + " WHERE conversacion_id = ? AND id = ?", (rs, row) -> rs.getString(1), id, confirmacion);
        if (!registrado.isEmpty()) return leer(registrado.getFirst(), ChatIAResponseDTO.class);
        if (!confirmacion.equals(estado.confirmacion()) || estado.borrador() == null) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "La confirmación venció o el resumen cambió.");
        }
        var respuesta = ejecutar.apply(estado.borrador());
        var resultado = escribir(respuesta);
        jdbc.update("INSERT INTO " + CONFIRMACIONES + " (conversacion_id, id, resultado) VALUES (?, ?, ?)",
                id, confirmacion, resultado);
        actualizarBorrador(id, borradorRestante.apply(estado.borrador(), respuesta), null, null);
        guardarMensaje(id, "usuario", "Confirmar");
        guardarMensaje(id, "asistente", resultado);
        return respuesta;
    }

    @Transactional
    public void descartar(Ambito ambito, UUID id, UUID confirmacion) {
        var estado = estado(ambito, id, true);
        if (!confirmacion.equals(estado.confirmacion())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "El resumen cambió o venció.");
        }
        actualizarBorrador(id, null, null, null);
        guardarMensaje(id, "usuario", "Cancelar");
        guardarMensaje(id, "asistente", escribir(new ChatIAResponseDTO(ChatIAResponseDTO.Estado.ANSWER, "Borrador descartado.")));
    }

    private void actualizarBorrador(UUID id, String borrador, UUID confirmacion, String resumen) {
        jdbc.update("UPDATE " + CHATS + " SET actualizado_en = CURRENT_TIMESTAMP, version = version + 1,"
                        + " borrador = ?, borrador_en = CASE WHEN ? THEN CURRENT_TIMESTAMP ELSE NULL END,"
                        + " confirmacion = ?, resumen_confirmacion = ? WHERE id = ?", borrador, borrador != null, confirmacion, resumen, id);
    }

    private void guardarMensaje(UUID id, String autor, String contenido) {
        jdbc.update("INSERT INTO " + MENSAJES + " (conversacion_id, autor, contenido) VALUES (?, ?, ?)",
                id, autor, contenido);
    }

    String escribir(Object valor) {
        try {
            return json.writeValueAsString(valor);
        } catch (com.fasterxml.jackson.core.JsonProcessingException error) {
            throw new IllegalStateException("No se pudo guardar el contenido del chat.", error);
        }
    }

    <T> T leer(String valor, Class<T> tipo) {
        try {
            return json.readValue(valor, tipo);
        } catch (com.fasterxml.jackson.core.JsonProcessingException error) {
            throw new IllegalStateException("No se pudo leer el contenido del chat.", error);
        }
    }
}
