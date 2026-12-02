package com.restopilot.backend.modules.ia.service;

import com.restopilot.backend.modules.catalogo.dto.PlatoResponseDTO;
import com.restopilot.backend.modules.catalogo.service.PlatoService;
import com.restopilot.backend.modules.pedidos.dto.DetallePedidoResponseDTO;
import com.restopilot.backend.modules.pedidos.dto.PedidoResponseDTO;
import com.restopilot.backend.modules.pedidos.entity.TipoEntrega;
import com.restopilot.backend.modules.pedidos.service.PedidoService;
import com.restopilot.backend.modules.pedidos.service.CotizarDeliveryService;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class CarritoConversacionalTest {
    @Test
    void conservaCantidadesPorRestauranteYUsaPreciosDeLaCarta() {
        var platos = mock(PlatoService.class);
        var chats = mock(ConversacionesAgente.class);
        var id = UUID.randomUUID();
        var chaufa = plato(3L, "Chaufa", "16.50");
        var sopa = plato(4L, "Sopa", "12.00");
        when(platos.listarPorRestaurante(1L)).thenReturn(List.of(chaufa, sopa));
        when(platos.listarPorRestaurante(2L)).thenReturn(List.of(plato(9L, "Chaufa especial", "22.00")));
        when(chats.ultimosPlatos(id)).thenReturn(List.of(HerramientasCliente.tarjetaCarta(sopa, null),
                HerramientasCliente.tarjetaCarta(chaufa, null)));
        var servicio = new CarritoConversacional(platos, chats, mock(PedidoService.class), mock(CotizarDeliveryService.class));

        var primero = servicio.consultar("agrega dos del segundo", 1L, id, null);
        assertEquals(new BigDecimal("33.00"), primero.respuesta().carrito().subtotal());
        var otroLocal = servicio.consultar("agrega plato #9", 2L, id, primero.borrador());
        assertEquals(new BigDecimal("22.00"), otroLocal.respuesta().carrito().subtotal());
        var quitar = servicio.consultar("quita 1 plato #3", 1L, id, otroLocal.borrador());
        assertEquals(1, quitar.respuesta().carrito().lineas().getFirst().cantidad());
        assertEquals(new BigDecimal("16.50"), quitar.respuesta().carrito().subtotal());
        assertEquals(1, quitar.borrador().locales().get(2L).get(9L));
    }

    @Test
    void revisarPedidoPreparaConfirmacionConPreciosVigentesSinRegistrarlo() {
        var platos = mock(PlatoService.class);
        var pedidos = mock(PedidoService.class);
        var servicio = new CarritoConversacional(platos, mock(ConversacionesAgente.class), pedidos, mock(CotizarDeliveryService.class));
        var borrador = new CarritoConversacional.Borrador(Map.of(1L, Map.of(3L, 2)));
        var plato = plato(3L, "Chaufa", "16.50");
        when(platos.listarPorRestaurante(1L)).thenReturn(List.of(plato));

        var revision = servicio.consultar("revisar pedido para recoger", 1L, null, borrador);

        assertNotNull(revision.confirmacion());
        assertEquals(Map.of(3L, new BigDecimal("16.50")), revision.borrador().preciosConfirmados());
        assertTrue(revision.respuesta().mensaje().contains("2 × Chaufa"));
        verifyNoInteractions(pedidos);

        plato.setDisponible(false);
        var agotado = servicio.consultar("revisar pedido para recoger", 1L, null, borrador);
        assertNull(agotado.confirmacion());
    }

    @Test
    void repetirRevisaPreciosYAgotadosAntesDeCombinarElCarrito() {
        var platos = mock(PlatoService.class);
        var pedidos = mock(PedidoService.class);
        var servicio = new CarritoConversacional(platos, mock(ConversacionesAgente.class), pedidos, mock(CotizarDeliveryService.class));
        var anterior = new CarritoConversacional.Borrador(Map.of(1L, Map.of(3L, 1)));
        var chaufa = new DetallePedidoResponseDTO(1L, 3L, "Chaufa", 2, new BigDecimal("15.00"), null, null);
        var sopa = new DetallePedidoResponseDTO(2L, 4L, "Sopa", 1, new BigDecimal("10.00"), null, null);
        var pedido = new PedidoResponseDTO(32L, 1L, "Local", 7L, null, null, null, TipoEntrega.RECOGER,
                null, null, null, null, List.of(chaufa, sopa), null, null);
        when(pedidos.getById(32L)).thenReturn(pedido);
        when(platos.listarPorRestaurante(1L)).thenReturn(List.of(plato(3L, "Chaufa", "17.00"), plato(5L, "Wantán", "12.00")));

        var revision = servicio.consultar("repite pedido #32", 2L, null, anterior);
        assertEquals(32L, revision.respuesta().carrito().pedidoAnteriorId());
        assertEquals(2, revision.respuesta().carrito().cambios().size());
        assertEquals(anterior.locales(), revision.borrador().locales());
        assertNull(revision.confirmacion());

        var aplicado = servicio.consultar("combinar carrito", 2L, null, revision.borrador());
        assertEquals(1L, aplicado.restauranteAplicado());
        assertEquals(3, aplicado.borrador().locales().get(1L).get(3L));
        assertEquals(5L, aplicado.respuesta().platos().getFirst().id());
        assertNull(aplicado.confirmacion());
    }

    @Test
    void cotizaDireccionConComaYSumaElEnvioAlCarrito() {
        var platos = mock(PlatoService.class);
        var delivery = mock(CotizarDeliveryService.class);
        var pedidos = mock(PedidoService.class);
        var servicio = new CarritoConversacional(platos, mock(ConversacionesAgente.class), pedidos, delivery);
        when(platos.listarPorRestaurante(1L)).thenReturn(List.of(plato(3L, "Chaufa", "16.50")));
        when(delivery.distritos(1L)).thenReturn(List.of("surco"));
        when(delivery.cotizar(1L, "Av. Benavides 123, Dpto. 4", "Surco"))
                .thenReturn(new CotizarDeliveryService.Cotizacion("Av. Benavides 123, Dpto. 4", "surco", new BigDecimal("7.00")));
        var borrador = new CarritoConversacional.Borrador(Map.of(1L, Map.of(3L, 2)));

        var paso = servicio.consultar("direccion av. benavides 123, dpto. 4, distrito surco",
                "Dirección Av. Benavides 123, Dpto. 4, distrito Surco", 1L, null, borrador);

        assertNotNull(paso.confirmacion());
        assertEquals(new BigDecimal("40.00"), paso.respuesta().carrito().delivery().total());
        verifyNoInteractions(pedidos);
    }

    @Test
    void retomarDeliveryRecuperaElFormularioDeDireccion() {
        var platos = mock(PlatoService.class);
        var delivery = mock(CotizarDeliveryService.class);
        var servicio = new CarritoConversacional(platos, mock(ConversacionesAgente.class), mock(PedidoService.class), delivery);
        when(platos.listarPorRestaurante(1L)).thenReturn(List.of(plato(3L, "Chaufa", "16.50")));
        when(delivery.distritos(1L)).thenReturn(List.of("surco"));
        var inicio = servicio.consultar("quiero delivery", 1L, null,
                new CarritoConversacional.Borrador(Map.of(1L, Map.of(3L, 2))));
        var retomado = servicio.consultar("sigamos", 1L, null, inicio.borrador());
        assertEquals(List.of("surco"), retomado.respuesta().carrito().delivery().distritos());
        assertEquals(new BigDecimal("33.00"), retomado.respuesta().carrito().subtotal());
        assertNull(retomado.confirmacion());
    }

    @Test
    void agregaDosDelPlatoMostradoSiEsInequivoco() {
        var platos = mock(PlatoService.class);
        var chats = mock(ConversacionesAgente.class);
        var servicio = new CarritoConversacional(platos, chats, mock(PedidoService.class), mock(CotizarDeliveryService.class));
        var id = UUID.randomUUID();
        var chaufa = plato(3L, "Chaufa", "16.50");
        var sopa = plato(4L, "Sopa", "12.00");
        when(platos.listarPorRestaurante(1L)).thenReturn(List.of(chaufa, sopa));
        when(chats.ultimosPlatos(id)).thenReturn(List.of(HerramientasCliente.tarjetaCarta(chaufa, null)),
                List.of(HerramientasCliente.tarjetaCarta(chaufa, null), HerramientasCliente.tarjetaCarta(sopa, null)));

        var elegido = servicio.consultar("agregame dos", 1L, id, null);
        assertEquals(2, elegido.respuesta().carrito().lineas().getFirst().cantidad());
        var ambiguo = servicio.consultar("agregame dos", 1L, id, elegido.borrador());
        assertNull(ambiguo.borrador());
        assertTrue(ambiguo.respuesta().mensaje().contains("Qué plato"));
    }

    @Test
    void conservaLaDireccionMientrasEsperaElDistrito() {
        var platos = mock(PlatoService.class);
        var delivery = mock(CotizarDeliveryService.class);
        var servicio = new CarritoConversacional(platos, mock(ConversacionesAgente.class), mock(PedidoService.class), delivery);
        when(platos.listarPorRestaurante(1L)).thenReturn(List.of(plato(3L, "Chaufa", "16.50")));
        when(delivery.distritos(1L)).thenReturn(List.of("surco"));
        when(delivery.cotizar(1L, "Av. Benavides 123", "surco"))
                .thenReturn(new CotizarDeliveryService.Cotizacion("Av. Benavides 123", "surco", new BigDecimal("7.00")));
        var borrador = new CarritoConversacional.Borrador(Map.of(1L, Map.of(3L, 2)));

        var calle = servicio.consultar("direccion av. benavides 123", "Dirección Av. Benavides 123", 1L, null, borrador);
        assertNull(calle.confirmacion());
        assertEquals("Av. Benavides 123", calle.respuesta().carrito().delivery().direccion());
        var cotizado = servicio.consultar("el distrito es surco", 1L, null, calle.borrador());
        assertNotNull(cotizado.confirmacion());
        assertEquals(new BigDecimal("40.00"), cotizado.respuesta().carrito().delivery().total());
    }

    private static PlatoResponseDTO plato(Long id, String nombre, String precio) {
        var plato = new PlatoResponseDTO();
        plato.setId(id);
        plato.setNombre(nombre);
        plato.setPrecio(new BigDecimal(precio));
        plato.setDisponible(true);
        return plato;
    }
}
