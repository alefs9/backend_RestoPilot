package com.restopilot.backend.modules.ia.service;

import com.restopilot.backend.modules.reservas.dto.ReservaResponseDTO;
import com.restopilot.backend.modules.reservas.entity.EstadoReserva;
import com.restopilot.backend.modules.reservas.service.ReservaService;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class SeguimientoReservasChatTest {
    @Test
    void conservaLaIntencionDeCancelarAlElegirYExigeConfirmacion() {
        var reservas = mock(ReservaService.class);
        var conversaciones = mock(ConversacionesAgente.class);
        var reloj = Clock.fixed(Instant.parse("2026-11-28T16:00:00Z"), ZoneId.of("America/Lima"));
        var chat = UUID.randomUUID();
        var primera = reserva(4L, EstadoReserva.CONFIRMADA);
        var segunda = reserva(9L, EstadoReserva.CONFIRMADA);
        when(reservas.obtenerMisReservas()).thenReturn(List.of(primera, segunda));
        when(reservas.obtenerReservaPorId(9L)).thenReturn(segunda);
        when(reservas.prepararCancelacionReserva(9L)).thenReturn(segunda);
        when(reservas.cancelarReserva(9L, null)).thenReturn(reserva(9L, EstadoReserva.CANCELADA));
        var flujo = new SeguimientoReservasChat(reservas, conversaciones, reloj);

        var opciones = flujo.consultar("Cancela mi reserva", chat);
        assertNull(opciones.confirmarReserva());
        when(conversaciones.ultimasReservas(chat)).thenReturn(opciones.respuesta().reservas());
        var resumen = flujo.consultar("La segunda", chat);
        assertEquals(9L, resumen.confirmarReserva());
        assertTrue(resumen.respuesta().mensaje().contains("20:00"));
        assertTrue(resumen.respuesta().mensaje().contains("3 personas"));
        verify(reservas, never()).cancelarReserva(anyLong(), any());

        assertEquals("cancelada", flujo.cancelar(9L).reservas().getFirst().estado());
        verify(reservas).cancelarReserva(9L, null);

        var ultima = flujo.consultar("okey quiero ver mi ultima reserva", chat);
        assertNotNull(ultima);
        assertEquals(9L, ultima.respuesta().reservas().getFirst().id());
        assertNull(flujo.consultar("Quiero hacer una reserva", chat));
    }

    private static ReservaResponseDTO reserva(Long id, EstadoReserva estado) {
        return new ReservaResponseDTO(id, 1L, 1, 1L, "Central", 2L, "Cliente",
                LocalDate.of(2026, 11, 30), LocalTime.of(20, 0), LocalTime.of(21, 30), 3,
                estado, null, null, null);
    }
}
