package com.restopilot.backend.modules.ia.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.restopilot.backend.modules.auth.entity.Rol;
import com.restopilot.backend.modules.auth.entity.Usuario;
import com.restopilot.backend.modules.auth.repository.UsuarioRepository;
import com.restopilot.backend.modules.ia.dto.ChatIAResponseDTO;
import com.restopilot.backend.modules.ia.service.ConversacionesAgente;
import com.restopilot.backend.modules.ia.service.RangoReporte;
import com.restopilot.backend.modules.reportes.dto.ReporteResponseDTO;
import com.restopilot.backend.modules.reportes.dto.TipoReporte;
import com.restopilot.backend.modules.reportes.service.ReporteService;
import com.restopilot.backend.modules.restaurante.entity.Restaurante;
import com.restopilot.backend.modules.restaurante.repository.RestauranteRepository;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.model.tool.ToolCallingChatOptions;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.nullable;
import static org.mockito.Mockito.when;

/**
 * Aceptación del contexto temporal: el segundo mensaje de un mismo chat debe
 * reutilizar el rango del primer reporte sin volver a pedir las fechas.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "spring.datasource.url=jdbc:h2:mem:agente_ia_contexto;MODE=PostgreSQL;DB_CLOSE_DELAY=-1",
        "spring.ai.model.chat=none"
})
class AgenteIAContextoRangoHttpTest {
    private static final String MENSAJES = "/api/ia/conversaciones/mensajes";
    private static final String PASSWORD = "Password123!";
    private static final LocalDate INICIO = LocalDate.of(2026, 11, 1);
    private static final LocalDate FIN = LocalDate.of(2026, 11, 15);

    @Autowired TestRestTemplate http;
    @Autowired UsuarioRepository usuarios;
    @Autowired RestauranteRepository restaurantes;
    @Autowired PasswordEncoder encoder;
    @MockitoBean ChatModel modelo;
    @MockitoBean ConversacionesAgente chats;
    @MockitoBean ReporteService reportes;

    private Restaurante restaurante;
    private final UUID conversacionId = UUID.randomUUID();
    private final AtomicReference<ChatIAResponseDTO> ultimaRespuesta = new AtomicReference<>();

    @BeforeEach
    void setup() {
        restaurante = restaurantes.saveAndFlush(Restaurante.builder()
                .nombre("Restaurante Contexto")
                .horaApertura(LocalTime.of(8, 0))
                .horaCierre(LocalTime.of(23, 0))
                .build());

        when(chats.disponible()).thenReturn(true);
        when(chats.guardar(any(), nullable(ConversacionesAgente.Estado.class), anyString(),
                any(), nullable(String.class), nullable(UUID.class), anyBoolean(), nullable(Long.class)))
                .thenAnswer(invocation -> {
                    ultimaRespuesta.set(invocation.getArgument(3, ChatIAResponseDTO.class));
                    return conversacionId;
                });
        when(chats.ultimoReporte(any(), eq(conversacionId))).thenAnswer(invocation -> {
            var respuesta = ultimaRespuesta.get();
            var datos = respuesta == null ? null : respuesta.datos();
            return datos == null ? null : new RangoReporte(datos.fechaInicio(), datos.fechaFin(), datos.tipo());
        });
        when(chats.estado(any(), eq(conversacionId), eq(false))).thenAnswer(invocation ->
                new ConversacionesAgente.Estado(
                        new ConversacionesAgente.Resumen(conversacionId, "Chat", OffsetDateTime.now()),
                        null, null, null, 0, restaurante.getId()));

        when(reportes.generarReporte(INICIO, FIN, TipoReporte.ATENCIONES))
                .thenReturn(new ReporteResponseDTO("ok", null, null, 5, null, null, 3, 2));
        when(reportes.generarReporte(INICIO, FIN, TipoReporte.PLATOS))
                .thenReturn(new ReporteResponseDTO("ok", List.of("Lomo saltado (5 unidades)"),
                        null, null, null, null));

        when(modelo.call(any(Prompt.class))).thenAnswer(invocation -> {
            Prompt prompt = invocation.getArgument(0);
            if (!(prompt.getOptions() instanceof ToolCallingChatOptions opciones)
                    || opciones.getToolCallbacks().isEmpty()) {
                return new ChatResponse(List.of(new Generation(new AssistantMessage("{\"tipo\":\"CONSULTA\"}"))));
            }
            boolean anual = prompt.getUserMessage().getText().contains("enero a diciembre");
            var nombre = anual ? "platosMasVendidos" : "volumenAtencion";
            var herramienta = opciones.getToolCallbacks().stream()
                    .filter(tool -> nombre.equals(tool.getToolDefinition().name()))
                    .findFirst().orElseThrow();
            herramienta.call(anual
                    ? "{\"fechaInicio\":\"2026-01-01\",\"fechaFin\":\"2026-12-31\"}"
                    : "{\"fechaInicio\":\"2026-11-01\",\"fechaFin\":\"2026-11-15\"}");
            return new ChatResponse(List.of(new Generation(new AssistantMessage("Respuesta simulada"))));
        });
    }

    @Test
    @DisplayName("Aceptación: el segundo reporte del mismo chat reutiliza el rango y muestra las fechas")
    void reutilizaElRangoEnElMismoChat() {
        var jwt = loginAdmin();

        var primero = http.postForEntity(MENSAJES, new HttpEntity<>(Map.of(
                "mensaje", "¿Cuál fue el volumen de atención del 1 al 15 de noviembre de 2026?",
                "restauranteId", restaurante.getId()), headers(jwt)), JsonNode.class);
        assertEquals(HttpStatus.OK, primero.getStatusCode());
        var id = UUID.fromString(primero.getBody().path("conversacionId").asText());
        assertEquals("ATENCIONES", primero.getBody().at("/respuesta/datos/tipo").asText());
        assertEquals(INICIO.toString(), primero.getBody().at("/respuesta/datos/fechaInicio").asText());
        assertEquals(FIN.toString(), primero.getBody().at("/respuesta/datos/fechaFin").asText());

        var segundo = http.postForEntity(MENSAJES, new HttpEntity<>(Map.of(
                "mensaje", "Ahora muéstrame los platos más vendidos para el mismo rango",
                "restauranteId", restaurante.getId(),
                "conversacionId", id.toString()), headers(jwt)), JsonNode.class);
        assertEquals(HttpStatus.OK, segundo.getStatusCode());
        assertEquals("PLATOS", segundo.getBody().at("/respuesta/datos/tipo").asText());
        assertEquals(INICIO.toString(), segundo.getBody().at("/respuesta/datos/fechaInicio").asText());
        assertEquals(FIN.toString(), segundo.getBody().at("/respuesta/datos/fechaFin").asText());
        assertTrue(segundo.getBody().at("/respuesta/mensaje").asText().contains("2026-11-01 a 2026-11-15"));
        assertEquals(id.toString(), segundo.getBody().path("conversacionId").asText());

    }

    @Test
    void conservaPlatosCuandoElSegundoMensajeSoloCambiaElPeriodo() {
        var jwt = loginAdmin();
        when(reportes.generarReporte(LocalDate.of(2026, 1, 1), LocalDate.of(2026, 12, 31), TipoReporte.PLATOS))
                .thenReturn(new ReporteResponseDTO("ok", List.of("Pescado a la plancha (13 unidades)"),
                        null, null, null, null));
        var primero = http.postForEntity(MENSAJES, new HttpEntity<>(Map.of(
                "mensaje", "¿Qué platos se vendieron más de enero a diciembre de 2026?",
                "restauranteId", restaurante.getId()), headers(jwt)), JsonNode.class);
        assertEquals(HttpStatus.OK, primero.getStatusCode());
        assertEquals("PLATOS", primero.getBody().at("/respuesta/datos/tipo").asText());
        assertEquals("2026-01-01", primero.getBody().at("/respuesta/datos/fechaInicio").asText());
        assertEquals("2026-12-31", primero.getBody().at("/respuesta/datos/fechaFin").asText());
        var id = UUID.fromString(primero.getBody().path("conversacionId").asText());

        var marzo = LocalDate.of(2026, 3, 1);
        var octubre = LocalDate.of(2026, 10, 31);
        when(reportes.generarReporte(marzo, octubre, TipoReporte.PLATOS))
                .thenReturn(new ReporteResponseDTO("ok", List.of("Lomo saltado (8 unidades)"),
                        null, null, null, null));
        var segundo = http.postForEntity(MENSAJES, new HttpEntity<>(Map.of(
                "mensaje", "y de marzo a octube de 2026?",
                "restauranteId", restaurante.getId(),
                "conversacionId", id.toString()), headers(jwt)), JsonNode.class);
        assertEquals(HttpStatus.OK, segundo.getStatusCode());
        assertEquals(id.toString(), segundo.getBody().path("conversacionId").asText());
        assertEquals("PLATOS", segundo.getBody().at("/respuesta/datos/tipo").asText());
        assertEquals(marzo.toString(), segundo.getBody().at("/respuesta/datos/fechaInicio").asText());
        assertEquals(octubre.toString(), segundo.getBody().at("/respuesta/datos/fechaFin").asText());
    }

    @Test
    @DisplayName("La ruta administrativa también reutiliza el rango cuando recibe conversacionId")
    void laRutaAdministrativaReutilizaElRangoConConversacionId() {
        var jwt = loginAdmin();

        var primero = http.postForEntity(MENSAJES, new HttpEntity<>(Map.of(
                "mensaje", "¿Cuál fue el volumen de atención del 1 al 15 de noviembre de 2026?",
                "restauranteId", restaurante.getId()), headers(jwt)), JsonNode.class);
        assertEquals(HttpStatus.OK, primero.getStatusCode());
        var id = primero.getBody().path("conversacionId").asText();

        var segundo = http.postForEntity("/api/ia/admin/chat", new HttpEntity<>(Map.of(
                "mensaje", "Ahora muéstrame los platos más vendidos para el mismo rango",
                "restauranteId", restaurante.getId(),
                "conversacionId", id), headers(jwt)), JsonNode.class);
        assertEquals(HttpStatus.OK, segundo.getStatusCode());
        assertEquals("PLATOS", segundo.getBody().at("/datos/tipo").asText());
        assertEquals(INICIO.toString(), segundo.getBody().at("/datos/fechaInicio").asText());
        assertEquals(FIN.toString(), segundo.getBody().at("/datos/fechaFin").asText());
        assertTrue(segundo.getBody().path("mensaje").asText().contains("2026-11-01 a 2026-11-15"));
    }

    private HttpHeaders headers(String jwt) {
        var headers = new HttpHeaders();
        headers.setBearerAuth(jwt);
        return headers;
    }

    private String loginAdmin() {
        String correo = UUID.randomUUID() + "@admin-contexto.test";
        usuarios.saveAndFlush(Usuario.builder()
                .nombreCompleto("Administrador Contexto")
                .correo(correo)
                .passwordHash(encoder.encode(PASSWORD))
                .rol(Rol.ADMINISTRADOR)
                .restaurante(restaurante)
                .habilitado(true)
                .build());

        var resp = http.postForEntity("/api/auth/login",
                Map.of("correo", correo, "password", PASSWORD), JsonNode.class);
        assertEquals(HttpStatus.OK, resp.getStatusCode());
        return resp.getBody().path("token").asText();
    }
}
