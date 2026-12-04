package com.restopilot.backend.modules.ia.service;

import com.restopilot.backend.modules.pedidos.dto.DetallePedidoResponseDTO;
import com.restopilot.backend.modules.pedidos.dto.PedidoResponseDTO;
import com.restopilot.backend.modules.pedidos.entity.EstadoPedido;
import com.restopilot.backend.modules.pedidos.service.PedidoService;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageImpl;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class SeguimientoPedidosChatTest {
    @Test
    void preparaElPedidoDictadoConNumeroYPuntuacion() {
        var pedidos = mock(PedidoService.class);
        var flujo = new SeguimientoPedidosChat(pedidos, mock(ConversacionesAgente.class));
        var pedido = pedido(48L);
        when(pedidos.getById(48L)).thenReturn(pedido);
        when(pedidos.prepararCancelacionPropia(48L)).thenReturn(pedido);

        var consulta = flujo.consultar("¿Cuál es el estado de mi pedido número 48?", null);
        assertEquals(48L, consulta.respuesta().pedidoId());
        when(pedidos.getMisPedidos(any())).thenReturn(new PageImpl<>(List.of(pedido)));
        var natural = flujo.consultar("okey quiero ver mi ultimo pedido", UUID.randomUUID());
        assertEquals(48L, natural.respuesta().pedidoId());
        assertEquals(1, natural.respuesta().pedidos().size());
        var solicitud = flujo.consultar("Quiero cancelar mi pedido número 48.", null);
        assertEquals(48L, solicitud.confirmarPedido());
        verify(pedidos, never()).getMisPedidosActivos(any());
        verify(pedidos, never()).cancelarPedidoPropio(any());
    }

    @Test
    void eligeEntrePedidosActivosYResumeSinEjecutarLaCancelacion() {
        var pedidos = mock(PedidoService.class);
        var chats = mock(ConversacionesAgente.class);
        var flujo = new SeguimientoPedidosChat(pedidos, chats);
        var id = UUID.randomUUID();
        var pedido = pedido(48L);
        when(pedidos.getMisPedidosActivos(any())).thenReturn(new PageImpl<>(List.of(pedido(51L), pedido)));
        when(pedidos.getById(48L)).thenReturn(pedido);
        when(pedidos.prepararCancelacionPropia(48L)).thenReturn(pedido);

        var lista = flujo.consultar("¿Cómo va mi pedido?", id);
        assertEquals(2, lista.respuesta().pedidos().size());
        when(chats.ultimosPedidos(id)).thenReturn(lista.respuesta().pedidos());
        var seleccionado = flujo.consultar("El segundo", id);
        assertEquals(48L, seleccionado.respuesta().pedidoId());

        when(chats.pedidoSeleccionado(id)).thenReturn(48L);
        var pendiente = flujo.consultar("Cancélalo", id);
        assertEquals(48L, pendiente.confirmarPedido());
        assertTrue(pendiente.respuesta().mensaje().contains("2 × Chaufa"));
        assertTrue(pendiente.respuesta().mensaje().contains("S/ 40.00"));
        verify(pedidos, never()).cancelarPedidoPropio(any());

        flujo.cancelar(48L);
        verify(pedidos).cancelarPedidoPropio(48L);
    }

    private static PedidoResponseDTO pedido(Long id) {
        return new PedidoResponseDTO(id, 2L, "Central", 3L, "Cliente", null, EstadoPedido.PENDIENTE,
                null, null, new BigDecimal("40.00"), null, null,
                List.of(new DetallePedidoResponseDTO(1L, 1L, "Chaufa", 2, new BigDecimal("20"),
                        new BigDecimal("40"), null)), null, null);
    }
}
