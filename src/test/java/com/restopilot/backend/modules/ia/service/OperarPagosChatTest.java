package com.restopilot.backend.modules.ia.service;

import com.restopilot.backend.modules.pagos.dto.PagoResponseDTO;
import com.restopilot.backend.modules.pagos.entity.EstadoPago;
import com.restopilot.backend.modules.pagos.entity.MetodoPago;
import com.restopilot.backend.modules.pagos.service.PagoService;
import com.restopilot.backend.modules.pedidos.dto.PedidoResponseDTO;
import com.restopilot.backend.modules.pedidos.entity.EstadoPedido;
import com.restopilot.backend.modules.pedidos.entity.TipoEntrega;
import com.restopilot.backend.modules.pedidos.service.PedidoService;
import java.math.BigDecimal;
import java.time.Clock;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class OperarPagosChatTest {
    @Test
    void corrigeImporteYPideReferenciaAntesDePrepararElRegistro() {
        var pagos = mock(PagoService.class);
        var pedidos = mock(PedidoService.class);
        var pedido = new PedidoResponseDTO(48L, 1L, "Central", 2L, "Cliente", null,
                EstadoPedido.LISTO, TipoEntrega.DELIVERY, null, new BigDecimal("40.00"),
                null, null, List.of(), null, null);
        when(pedidos.getById(48L)).thenReturn(pedido);
        when(pagos.registrarPago(eq(48L), any(), eq(true))).thenReturn(PagoResponseDTO.builder()
                .pedidoId(48L).monto(pedido.total()).estado(EstadoPago.PAGADO).metodo(MetodoPago.YAPE)
                .mensaje("Pago registrado.").build());
        var flujo = new OperarPagosChat(pagos, pedidos, mock(ConversacionesAgente.class), Clock.systemUTC());

        String inicio = "Me pagaron S/ 45 por Yape el pedido 48";
        var diferencia = flujo.consultar(inicio, inicio.toLowerCase(), null, 1L, null);
        assertFalse(diferencia.listo());
        assertTrue(diferencia.respuesta().mensaje().contains("40.00"));
        assertNull(diferencia.registro().monto());

        var referencia = flujo.consultar("S/ 40", "s/ 40", null, 1L, diferencia.registro());
        assertFalse(referencia.listo());
        assertTrue(referencia.respuesta().mensaje().contains("referencia"));
        var retomado = flujo.consultar("Sigamos", "sigamos", null, 1L, referencia.registro());
        assertFalse(retomado.listo());
        assertEquals(referencia.registro(), retomado.registro());
        assertTrue(retomado.respuesta().mensaje().contains("referencia"));
        var resumen = flujo.consultar("referencia AB12", "referencia ab12", null, 1L, retomado.registro());
        assertTrue(resumen.listo());
        assertEquals("AB12", resumen.registro().referencia());
        verify(pagos, never()).registrarPago(anyLong(), any(), anyBoolean());

        assertEquals("PAGADO", flujo.confirmar(1L, resumen.registro()).pagos().pedidos().getFirst().estado());
        verify(pagos).registrarPago(eq(48L), argThat(solicitud -> solicitud.getCodigoReferencia().equals("AB12")), eq(true));
    }
}
