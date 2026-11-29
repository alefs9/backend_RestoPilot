package com.restopilot.backend.modules.ia.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.restopilot.backend.modules.catalogo.dto.PlatoResponseDTO;
import com.restopilot.backend.modules.catalogo.service.PlatoService;
import com.restopilot.backend.modules.ia.dto.ChatIAResponseDTO;
import com.restopilot.backend.modules.reservas.dto.MesaDisponibilidadDTO;
import com.restopilot.backend.modules.reservas.service.ReservaService;
import com.restopilot.backend.modules.restaurante.dto.RestauranteResponseDTO;
import com.restopilot.backend.modules.restaurante.service.ConsultaRestauranteService;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.beans.factory.support.StaticListableBeanFactory;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class RouterConversacionalTest {
    private final ChatModel modelo = mock(ChatModel.class);
    private final ConversacionesAgente chats = mock(ConversacionesAgente.class);
    private final ReservaService reservas = mock(ReservaService.class);
    private final PlatoService platos = mock(PlatoService.class);
    private final ConsultaRestauranteService restaurantes = mock(ConsultaRestauranteService.class);
    private final ObjectMapper json = new ObjectMapper().findAndRegisterModules();
    private final UUID id = UUID.randomUUID();
    private final StaticListableBeanFactory beans = new StaticListableBeanFactory();
    private ConversacionesAgente.Estado estado;

    RouterConversacionalTest() {
        beans.addBean("modelo", modelo);
        when(chats.escribir(any())).thenAnswer(call -> json.writeValueAsString(call.getArgument(0)));
        when(chats.leer(anyString(), eq(RouterConversacional.Borrador.class)))
                .thenAnswer(call -> json.readValue(call.getArgument(0, String.class), RouterConversacional.Borrador.class));
        when(chats.guardar(any(), nullable(ConversacionesAgente.Estado.class), anyString(),
                any(), nullable(String.class), nullable(UUID.class), anyBoolean())).thenAnswer(call -> {
            var respuesta = call.getArgument(3, ChatIAResponseDTO.class);
            estado = new ConversacionesAgente.Estado(
                    new ConversacionesAgente.Resumen(id, "Chat", OffsetDateTime.now()),
                    call.getArgument(4), call.getArgument(5), respuesta.mensaje(), 0);
            return id;
        });
        when(chats.estado(any(), eq(id), eq(false))).thenAnswer(call -> estado);
    }

    @Test
    void actualizarComensalesReemplazaLaConfirmacionSinEscribirUnaReserva() {
        var fecha = LocalDate.now(java.time.ZoneId.of("America/Lima")).plusDays(2);
        interpretar("{\"tipo\":\"RESERVA\",\"fecha\":\"" + fecha + "\",\"hora\":\"20:00\",\"personas\":4}",
                "{\"tipo\":\"CONTINUAR\",\"personas\":5}");
        when(restaurantes.listar()).thenReturn(List.of(
                new RestauranteResponseDTO(1L, "La Terraza", null, true, true, true, false, null, null)));
        when(reservas.consultarDisponibilidad(eq(1L), eq(fecha), any(), any(), anyInt()))
                .thenReturn(List.of(new MesaDisponibilidadDTO(2L, 2, 6, null, null, true)));

        var router = router();
        var ambito = new ConversacionesAgente.Ambito(3L, "CLIENTE", null);
        var primero = router.enviar(ambito, null, "Reserva para cuatro", 1L);
        var segundo = router.enviar(ambito, primero.conversacionId(), "Mejor para cinco", null);

        assertNotNull(primero.confirmacion());
        assertNotNull(segundo.confirmacion());
        assertNotEquals(primero.confirmacion(), segundo.confirmacion());
        assertTrue(segundo.resumenConfirmacion().contains("La Terraza"));
        assertTrue(segundo.resumenConfirmacion().contains("5 personas"));
        verify(reservas, never()).registrarReserva(any());
    }

    @Test
    void resuelvePlatoAmbiguoAntesDePresentarConfirmacion() {
        interpretar("{\"tipo\":\"PLATO\",\"plato\":\"lomo\",\"disponible\":false}",
                "{\"tipo\":\"CONTINUAR\",\"plato\":\"Lomo saltado\"}");
        var saltado = new PlatoResponseDTO();
        saltado.setId(2L);
        saltado.setNombre("Lomo saltado");
        var pobre = new PlatoResponseDTO();
        pobre.setId(3L);
        pobre.setNombre("Lomo a lo pobre");
        when(platos.listarPorRestaurante(1L)).thenReturn(List.of(saltado, pobre));

        var router = router();
        var ambito = new ConversacionesAgente.Ambito(3L, "DUENO", 1L);
        var primero = router.enviar(ambito, null, "Se agotó el lomo", 1L);
        var segundo = router.enviar(ambito, primero.conversacionId(), "El saltado", 1L);

        assertNull(primero.confirmacion());
        assertTrue(primero.respuesta().mensaje().contains("Lomo a lo pobre"));
        assertNotNull(segundo.confirmacion());
        assertEquals("Marcar Lomo saltado como no disponible.", segundo.resumenConfirmacion());
        verify(platos, never()).cambiarDisponibilidad(any(), any());
    }

    private RouterConversacional router() {
        return new RouterConversacional(beans.getBeanProvider(ChatModel.class), chats, reservas, platos,
                restaurantes, mock(AgenteClienteService.class), mock(AgenteIAService.class));
    }

    private void interpretar(String primero, String segundo) {
        when(modelo.call(any(Prompt.class))).thenReturn(salida(primero), salida(segundo));
    }

    private ChatResponse salida(String texto) {
        return new ChatResponse(List.of(new Generation(new AssistantMessage(texto))));
    }
}
