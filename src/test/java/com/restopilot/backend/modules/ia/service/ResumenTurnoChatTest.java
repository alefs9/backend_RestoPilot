package com.restopilot.backend.modules.ia.service;

import com.restopilot.backend.modules.ia.dto.ChatIAResponseDTO;
import com.restopilot.backend.modules.ia.dto.ChatIAResponseDTO.Estado;
import com.restopilot.backend.modules.ia.dto.ChatIAResponseDTO.PagosChat;
import com.restopilot.backend.modules.ia.dto.ChatIAResponseDTO.PedidoChat;
import com.restopilot.backend.security.AccesoRestaurante;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ResumenTurnoChatTest {
    @Test
    void conservaLosRegistrosDeCadaFlujoYUsaLaFechaDelRestaurante() {
        var pedidos = mock(OperarPedidosChat.class);
        var reservas = mock(OperarReservasChat.class);
        var pagos = mock(OperarPagosChat.class);
        var acceso = mock(AccesoRestaurante.class);
        var reloj = Clock.fixed(Instant.parse("2026-11-29T01:10:00Z"), ZoneId.of("America/Lima"));
        var fecha = LocalDate.of(2026, 11, 28);
        var pedido = new PedidoChat(48L, "Central", "PENDIENTE", new BigDecimal("115.00"), List.of(), false);
        var cobros = new PagosChat(List.of(), new BigDecimal("115.00"), BigDecimal.ZERO, Map.of(), fecha, null);
        when(pedidos.cola(1L, false)).thenReturn(new OperarPedidosChat.Turno(
                new ChatIAResponseDTO(Estado.ANSWER, "Cola", null, null, null, null, List.of(pedido)), null));
        when(reservas.agenda(1L, true)).thenReturn(new OperarReservasChat.Turno(
                new ChatIAResponseDTO(Estado.NO_DATA, "Agenda vacía"), null, null));
        when(pagos.turno(1L, fecha.toString())).thenReturn(new OperarPagosChat.Turno(
                new ChatIAResponseDTO(Estado.ANSWER, "Cobros", null, null, null, null, null, null, null, cobros),
                null, false));
        var flujo = new ResumenTurnoChat(pedidos, reservas, pagos, acceso, reloj);

        var respuesta = flujo.consultar("¿que queda pendiente antes de cerrar?", 1L);

        assertEquals(fecha, respuesta.turno().fecha());
        assertEquals(List.of(pedido), respuesta.pedidos());
        assertNull(respuesta.reservas());
        assertEquals(cobros, respuesta.pagos());
        assertTrue(respuesta.mensaje().contains("S/ 115.00"));
        verify(acceso).exigirGestion(1L);
    }
}
