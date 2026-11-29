package com.restopilot.backend;

import com.restopilot.backend.core.exception.BusinessRuleException;
import com.restopilot.backend.core.exception.ResourceNotFoundException;
import com.restopilot.backend.modules.auth.entity.Rol;
import com.restopilot.backend.modules.auth.entity.Usuario;
import com.restopilot.backend.modules.catalogo.entity.Plato;
import com.restopilot.backend.modules.pedidos.dto.PedidoRequestDTO;
import com.restopilot.backend.modules.pedidos.dto.PedidoResponseDTO;
import com.restopilot.backend.modules.pedidos.entity.DetallePedido;
import com.restopilot.backend.modules.pedidos.entity.EstadoPedido;
import com.restopilot.backend.modules.pedidos.entity.Pedido;
import com.restopilot.backend.modules.pedidos.entity.TipoEntrega;
import com.restopilot.backend.modules.pedidos.mapper.PedidoMapper;
import com.restopilot.backend.modules.pedidos.repository.PedidoRepository;
import com.restopilot.backend.modules.pedidos.service.PedidoService;
import com.restopilot.backend.security.CurrentUser;
import com.restopilot.backend.modules.restaurante.entity.Restaurante;
import com.restopilot.backend.modules.restaurante.repository.RestauranteRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;

import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PedidoServiceTest {

    @Mock
    private PedidoRepository pedidoRepository;

    // Fingimos los repositorios
    @Mock
    private RestauranteRepository restauranteRepository;

    @Mock
    private PedidoMapper pedidoMapper;

    // Fingimos el utilitario de seguridad
    @Mock
    private CurrentUser currentUser;

    @Mock
    private com.restopilot.backend.security.AccesoRestaurante acceso;

    private java.time.Clock clock = java.time.Clock.fixed(java.time.Instant.parse("2026-10-07T17:00:00Z"), java.time.ZoneId.of("America/Lima"));

    private PedidoService pedidoService;

    @Mock private com.restopilot.backend.modules.catalogo.repository.PlatoRepository platos;
    @Mock private com.restopilot.backend.modules.reservas.repository.MesaRepository mesas;
    @Mock private com.restopilot.backend.modules.pagos.service.PagoService pagos;
    @Mock private com.restopilot.backend.modules.notificaciones.service.NotificacionService notificaciones;
    @Mock private com.restopilot.backend.modules.pedidos.service.CotizarDeliveryService delivery;

    @org.junit.jupiter.api.BeforeEach
    void configurarServicio() {
        pedidoService = new PedidoService(pedidoRepository, restauranteRepository, platos, pedidoMapper,
                currentUser, acceso, mesas, pagos, notificaciones, clock, delivery);
    }

    @Test
    void loteDeEstadosActualizaSoloLasTransicionesValidasDelRestaurante() {
        var local = new Restaurante();
        local.setId(1L);
        var otroLocal = new Restaurante();
        otroLocal.setId(2L);
        var cliente = new Usuario();
        cliente.setId(7L);
        var elegible = new Pedido();
        elegible.setId(48L);
        elegible.setRestaurante(local);
        elegible.setCliente(cliente);
        elegible.setEstado(EstadoPedido.EN_PREPARACION);
        var entregado = new Pedido();
        entregado.setId(52L);
        entregado.setRestaurante(local);
        entregado.setEstado(EstadoPedido.ENTREGADO);
        var ajeno = new Pedido();
        ajeno.setId(53L);
        ajeno.setRestaurante(otroLocal);
        ajeno.setEstado(EstadoPedido.EN_PREPARACION);

        when(pedidoRepository.findByIdForUpdate(48L)).thenReturn(Optional.of(elegible));
        when(pedidoRepository.findByIdForUpdate(52L)).thenReturn(Optional.of(entregado));
        when(pedidoRepository.findByIdForUpdate(53L)).thenReturn(Optional.of(ajeno));
        when(pedidoRepository.saveAndFlush(elegible)).thenReturn(elegible);

        var resultado = pedidoService.actualizarEstadosAsistente(1L, List.of(53L, 48L, 52L, 48L), EstadoPedido.LISTO);

        verify(acceso).exigirGestion(1L);
        verify(pedidoRepository).saveAndFlush(elegible);
        verify(pedidoRepository, never()).saveAndFlush(entregado);
        verify(pedidoRepository, never()).saveAndFlush(ajeno);
        assertEquals("Actualizado.", resultado.get(0).resultado());
        assertTrue(resultado.get(1).resultado().contains("ENTREGADO"));
        assertNull(resultado.get(2).pedido());
        assertEquals(EstadoPedido.LISTO, elegible.getEstado());
    }

    @Test
    void precioDistintoAlResumenNoRegistraPedido() {
        var local = new Restaurante();
        local.setId(1L);
        local.setActivo(true);
        var plato = new Plato();
        plato.setId(3L);
        plato.setRestauranteId(1L);
        plato.setNombre("Chaufa");
        plato.setDisponible(true);
        plato.setPrecio(new java.math.BigDecimal("17.00"));
        when(restauranteRepository.findById(1L)).thenReturn(Optional.of(local));
        when(platos.findById(3L)).thenReturn(Optional.of(plato));

        var detalle = new com.restopilot.backend.modules.pedidos.dto.DetallePedidoRequestDTO(3L, 2, null);
        var solicitud = new PedidoRequestDTO(1L, TipoEntrega.RECOGER, null, null, List.of(detalle));
        assertThrows(BusinessRuleException.class, () -> pedidoService.crearPedido(solicitud,
                java.util.Map.of(3L, new java.math.BigDecimal("16.50"))));
        verify(pedidoRepository, never()).save(any());
    }

    @Test
    @DisplayName("Debe lanzar excepción si el restaurante está inactivo")
    void crearPedido_RestauranteInactivo_LanzaExcepcion() {
        // 1. Preparamos el mock de CurrentUser
        Usuario usuarioMock = new Usuario();
        when(currentUser.get()).thenReturn(usuarioMock);

        // 2. Preparamos el mock del Restaurante (Fingimos que está inactivo)
        Restaurante restauranteInactivo = new Restaurante();
        restauranteInactivo.setId(1L);
        restauranteInactivo.setActivo(false); // Esto debe disparar tu BusinessRuleException

        when(restauranteRepository.findById(1L)).thenReturn(Optional.of(restauranteInactivo));

        // Pedido DELIVERY sin enviar mesa
        PedidoRequestDTO request = new PedidoRequestDTO(1L, TipoEntrega.DELIVERY, null, "Av. Lima 123", new ArrayList<>());

        // 3. Ejecutamos y validamos
        BusinessRuleException exception = assertThrows(BusinessRuleException.class, () -> {
            pedidoService.crearPedido(request);
        });

        assertTrue(exception.getMessage().contains("inactivo actualmente"));
    }

    @Test
    @DisplayName("Debe lanzar excepción si el restaurante está fuera del horario de atención")
    void crearPedido_FueraDeHorario_LanzaExcepcion() {
        Usuario usuarioMock = new Usuario();
        when(currentUser.get()).thenReturn(usuarioMock);

        Restaurante restauranteCerrado = new Restaurante();
        restauranteCerrado.setId(1L);
        restauranteCerrado.setActivo(true);
        // Forzamos un horario en el que siempre estará cerrado al ejecutar la prueba
        restauranteCerrado.setHoraApertura(LocalTime.now(clock).plusHours(1));
        restauranteCerrado.setHoraCierre(LocalTime.now(clock).plusHours(5));

        when(restauranteRepository.findById(1L)).thenReturn(Optional.of(restauranteCerrado));

        PedidoRequestDTO request = new PedidoRequestDTO(1L, TipoEntrega.LLEVAR, null, null, new ArrayList<>());

        BusinessRuleException exception = assertThrows(BusinessRuleException.class, () -> {
            pedidoService.crearPedido(request);
        });

        assertTrue(exception.getMessage().contains("fuera de su horario de atención"));
    }

    @Test
    @DisplayName("La cola de cocina debe priorizar los platos con mayor tiempo de preparación")
    void getPendientesCocina_PriorizaPorTiempoDePreparacion() {
        // Mockeamos la extracción de ID del restaurante desde el JWT
        when(currentUser.getRestauranteId()).thenReturn(1L);

        // Pedido 1: Plato rápido (5 min) creado hace 10 minutos
        Pedido pedidoRapido = new Pedido();
        pedidoRapido.setId(1L);
        pedidoRapido.setFechaCreacion(LocalDateTime.now().minusMinutes(10));
        Plato platoRapido = new Plato();
        platoRapido.setTiempoPreparacionMinutos(5);
        DetallePedido detalleRapido = new DetallePedido();
        detalleRapido.setPlato(platoRapido);
        pedidoRapido.setDetalles(List.of(detalleRapido));

        // Pedido 2: Plato complejo (15 min) creado recién (hace 2 min)
        Pedido pedidoComplejo = new Pedido();
        pedidoComplejo.setId(2L);
        pedidoComplejo.setFechaCreacion(LocalDateTime.now().minusMinutes(2));
        Plato platoComplejo = new Plato();
        platoComplejo.setTiempoPreparacionMinutos(15);
        DetallePedido detalleComplejo = new DetallePedido();
        detalleComplejo.setPlato(platoComplejo);
        pedidoComplejo.setDetalles(List.of(detalleComplejo));

        // La base entrega la pÃ¡gina en el orden de prioridad solicitado.
        when(pedidoRepository.findPendingIdsForKitchen(1L, List.of(EstadoPedido.PENDIENTE, EstadoPedido.EN_PREPARACION), PageRequest.of(0, 10)))
                .thenReturn(new org.springframework.data.domain.PageImpl<>(List.of(2L, 1L), PageRequest.of(0, 10), 2));
        when(pedidoRepository.findDetailedByIdIn(List.of(2L, 1L)))
                .thenReturn(List.of(pedidoRapido, pedidoComplejo));

        // Mock simple del Mapper
        when(pedidoMapper.toResponse(any(Pedido.class))).thenAnswer(invocation -> {
            Pedido p = invocation.getArgument(0);
            return new PedidoResponseDTO(p.getId(), null, null, null, null, null, null, null, null, null, p.getFechaCreacion(), null, null, null, null);
        });

        Page<PedidoResponseDTO> resultado = pedidoService.getPendientesCocina(PageRequest.of(0, 10));

        // Validación: El motor de priorización de tu PedidoService debe colocar el pedido complejo primero (15 min > 5 min), a pesar de que el rápido se creó antes.
        assertEquals(2, resultado.getContent().size());
        assertEquals(pedidoComplejo.getFechaCreacion(), resultado.getContent().getFirst().fechaCreacion());
    }

    @Test
    void cancelarPedidoPropioEsIdempotenteYNotificaUnaVez() {
        var pedido = pedidoCancelable();
        when(currentUser.get()).thenReturn(pedido.getCliente());
        when(pedidoRepository.findByIdForUpdate(51L)).thenReturn(Optional.of(pedido));

        pedidoService.cancelarPedidoPropio(51L);
        pedidoService.cancelarPedidoPropio(51L);

        assertEquals(EstadoPedido.CANCELADO, pedido.getEstado());
        verify(pedidoRepository).saveAndFlush(pedido);
        verify(notificaciones).enviar(23L, "Pedido #51: CANCELADO");
        verifyNoMoreInteractions(notificaciones);
    }

    @Test
    void cancelarPedidoPropioRechazaPlazoEstadoPagoYTitularidad() {
        var pedido = pedidoCancelable();
        var ajeno = new Usuario();
        ajeno.setId(24L);
        ajeno.setRol(Rol.CLIENTE);
        when(currentUser.get()).thenReturn(ajeno, pedido.getCliente());
        when(pedidoRepository.findByIdForUpdate(51L)).thenReturn(Optional.of(pedido));

        assertThrows(ResourceNotFoundException.class, () -> pedidoService.cancelarPedidoPropio(51L));
        pedido.setLimiteCancelacion(LocalDateTime.now(clock));
        assertThrows(BusinessRuleException.class, () -> pedidoService.cancelarPedidoPropio(51L));
        pedido.setLimiteCancelacion(LocalDateTime.now(clock).plusMinutes(1));
        pedido.setEstado(EstadoPedido.EN_PREPARACION);
        assertThrows(BusinessRuleException.class, () -> pedidoService.cancelarPedidoPropio(51L));
        pedido.setEstado(EstadoPedido.PENDIENTE);
        when(pagos.estaPagado(51L)).thenReturn(true);
        assertThrows(BusinessRuleException.class, () -> pedidoService.cancelarPedidoPropio(51L));

        verify(pedidoRepository, never()).saveAndFlush(any());
        verifyNoMoreInteractions(notificaciones);
    }

    private Pedido pedidoCancelable() {
        var cliente = new Usuario();
        cliente.setId(23L);
        cliente.setRol(Rol.CLIENTE);
        var pedido = new Pedido();
        pedido.setId(51L);
        pedido.setCliente(cliente);
        pedido.setEstado(EstadoPedido.PENDIENTE);
        pedido.setLimiteCancelacion(LocalDateTime.now(clock).plusMinutes(1));
        return pedido;
    }
}
