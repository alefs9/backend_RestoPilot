package com.restopilot.backend.modules.ia.service;

import com.restopilot.backend.modules.pedidos.entity.EstadoPedido;
import com.restopilot.backend.modules.pedidos.entity.TipoEntrega;
import com.restopilot.backend.modules.reportes.repository.ReporteRepository;
import com.restopilot.backend.security.AccesoRestaurante;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class CompararPeriodosChatTest {
    @Test
    void comparaHastaLaMismaHoraYConservaLosFiltros() {
        var reportes = mock(ReporteRepository.class);
        var chats = mock(ConversacionesAgente.class);
        var acceso = mock(AccesoRestaurante.class);
        var reloj = Clock.fixed(Instant.parse("2026-11-29T19:30:00Z"), ZoneId.of("America/Lima"));
        var servicio = new CompararPeriodosChat(reportes, chats, acceso, reloj);
        var fin = LocalDateTime.parse("2026-11-29T14:30:00");
        var inicio = fin.toLocalDate().atStartOfDay();
        var monto = new BigDecimal("32.00");
        when(reportes.pedidosParaComparar(8L, inicio, fin)).thenReturn(List.of(
                new Object[]{inicio.plusHours(13), TipoEntrega.DELIVERY, monto, inicio.plusHours(14), 1L, EstadoPedido.ENTREGADO},
                new Object[]{inicio.plusHours(10), TipoEntrega.DELIVERY, monto, inicio.plusHours(11), 2L, EstadoPedido.ENTREGADO},
                new Object[]{inicio.plusHours(12), TipoEntrega.SALON, monto, fin.plusHours(1), 3L, EstadoPedido.ENTREGADO}
        ));
        var chat = UUID.randomUUID();
        var primera = servicio.consultar("compara hoy con ayer solo delivery", 8L, chat).comparacion();
        assertEquals(fin.minusDays(1), primera.anterior().fin());
        assertEquals(2, primera.actual().pedidos());
        assertEquals(new BigDecimal("64.00"), primera.actual().ventas());
        assertNull(primera.actual().reservas());
        when(chats.ultimaComparacion(chat)).thenReturn(primera);

        var filtrada = servicio.consultar("solo almuerzo", 8L, chat).comparacion();
        assertEquals("DELIVERY", filtrada.canal());
        assertTrue(filtrada.almuerzo());
        assertEquals(1, filtrada.actual().pedidos());
        assertEquals(monto, filtrada.actual().ticket());
        assertEquals(1L, filtrada.actual().registros().getFirst().id());
        verify(acceso, times(2)).exigirGestion(8L);
    }
}
