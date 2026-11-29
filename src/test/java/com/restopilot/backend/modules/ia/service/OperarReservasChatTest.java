package com.restopilot.backend.modules.ia.service;

import com.restopilot.backend.modules.reservas.dto.ReservaResponseDTO;
import com.restopilot.backend.modules.reservas.entity.EstadoReserva;
import com.restopilot.backend.modules.reservas.service.AtencionReservaService;
import com.restopilot.backend.modules.reservas.service.ReservaService;
import com.restopilot.backend.security.AccesoRestaurante;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class OperarReservasChatTest {
    @Test
    void agendaSeleccionaPorHoraYReconoceLlegadaRegistradaMientrasSeRevisabaElResumen() {
        var reservas = mock(ReservaService.class);
        var atencion = mock(AtencionReservaService.class);
        var chats = mock(ConversacionesAgente.class);
        var acceso = mock(AccesoRestaurante.class);
        var reloj = Clock.fixed(Instant.parse("2026-11-28T12:15:00Z"), ZoneId.of("America/Lima"));
        var chat = UUID.randomUUID();
        var inicio = LocalDateTime.now(reloj).withHour(8).withMinute(0);
        var reserva = reserva(9L, inicio, null, true);
        when(reservas.obtenerReservasRestaurante(inicio.toLocalDate(), null))
                .thenReturn(List.of(reserva, reserva(7L, inicio.plusHours(2), null, true)));
        when(reservas.obtenerReservaPorId(9L)).thenReturn(reserva, reserva, reserva(9L, inicio, inicio.minusMinutes(4), false));
        var flujo = new OperarReservasChat(reservas, atencion, chats, acceso, reloj);

        var agenda = flujo.consultar("¿quien llega en la proxima hora?", chat, 1L);
        assertEquals(List.of(9L), agenda.respuesta().reservas().stream().map(item -> item.id()).toList());
        when(chats.ultimasReservas(chat)).thenReturn(agenda.respuesta().reservas());
        assertTrue(flujo.consultar("la de las ocho", chat, 1L).respuesta().reservas().getFirst().seleccionada());
        when(chats.reservaSeleccionada(chat)).thenReturn(9L);

        var propuesta = flujo.consultar("ya llego ese grupo", chat, 1L);
        assertEquals(OperarReservasChat.Accion.LLEGADA, propuesta.accion());
        assertTrue(propuesta.respuesta().mensaje().contains("3 personas"));
        var resultado = flujo.confirmar(1L, propuesta.id(), propuesta.accion());
        assertTrue(resultado.mensaje().contains("07:56"));
        verifyNoInteractions(atencion);
    }

    private static ReservaResponseDTO reserva(Long id, LocalDateTime inicio, LocalDateTime llegada, boolean puedeLlegar) {
        return new ReservaResponseDTO(id, 3L, 3, 1L, "Central", 5L, "Andrea",
                inicio.toLocalDate(), inicio.toLocalTime(), inicio.plusHours(1).toLocalTime(), 3,
                EstadoReserva.CONFIRMADA, null, null, null, llegada, null, null, null, null, puedeLlegar, false);
    }
}
