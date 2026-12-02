package com.restopilot.backend.modules.pedidos.service;

import com.restopilot.backend.core.exception.*;
import com.restopilot.backend.modules.auth.entity.*;
import com.restopilot.backend.modules.catalogo.entity.Plato;
import com.restopilot.backend.modules.catalogo.repository.PlatoRepository;
import com.restopilot.backend.modules.pedidos.dto.*;
import com.restopilot.backend.modules.pedidos.entity.*;
import com.restopilot.backend.modules.pedidos.mapper.PedidoMapper;
import com.restopilot.backend.modules.pedidos.repository.PedidoRepository;
import com.restopilot.backend.modules.restaurante.entity.Restaurante;
import com.restopilot.backend.modules.restaurante.repository.RestauranteRepository;
import com.restopilot.backend.modules.reservas.repository.MesaRepository;
import com.restopilot.backend.modules.pagos.service.PagoService;
import com.restopilot.backend.modules.notificaciones.service.NotificacionService;
import com.restopilot.backend.security.*;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;

@Service
@RequiredArgsConstructor
public class PedidoService {
    private final PedidoRepository pedidoRepository;
    private final RestauranteRepository restauranteRepository;
    private final PlatoRepository platoRepository;
    private final PedidoMapper pedidoMapper;
    private final CurrentUser currentUser;
    private final AccesoRestaurante acceso;
    private final MesaRepository mesaRepository;
    private final PagoService pagos;
    private final NotificacionService notificaciones;
    private final Clock clock;
    private final CotizarDeliveryService delivery;

    @Transactional
    public PedidoResponseDTO crearPedido(PedidoRequestDTO request) {
        return crearPedido(request, null);
    }

    @Transactional
    public PedidoResponseDTO crearPedido(PedidoRequestDTO request, java.util.Map<Long, BigDecimal> preciosConfirmados) {
        return crearPedido(request, preciosConfirmados, null);
    }

    @Transactional
    public PedidoResponseDTO crearPedido(PedidoRequestDTO request, java.util.Map<Long, BigDecimal> preciosConfirmados,
                                         CotizarDeliveryService.Cotizacion envio) {
        Usuario cliente = currentUser.get();
        var encontrado = envio == null ? restauranteRepository.findById(request.restauranteId())
                : restauranteRepository.findByIdForUpdate(request.restauranteId());
        Restaurante restaurante = encontrado.orElseThrow(() -> new ResourceNotFoundException("Restaurante no encontrado"));
        if (!Boolean.TRUE.equals(restaurante.getActivo())) {
            throw new BusinessRuleException("Lo sentimos, el restaurante se encuentra inactivo actualmente.");
        }
        LocalTime ahora = LocalTime.now(clock);
        if (restaurante.getHoraApertura() != null && restaurante.getHoraCierre() != null
                && (ahora.isBefore(restaurante.getHoraApertura()) || !ahora.isBefore(restaurante.getHoraCierre()))) {
            throw new BusinessRuleException("El restaurante está fuera de su horario de atención.");
        }
        Pedido pedido = new Pedido();
        pedido.setRestaurante(restaurante);
        pedido.setCliente(cliente);
        pedido.setEstado(EstadoPedido.PENDIENTE);
        pedido.setFechaCreacion(LocalDateTime.now(clock));
        pedido.setLimiteCancelacion(LocalDateTime.now(clock).plusMinutes(5));
        pedido.setDetalles(new ArrayList<>());
        aplicarModalidad(pedido, request);
        if (envio != null) {
            if (request.tipoEntrega() != TipoEntrega.DELIVERY || !envio.destino().equals(pedido.getDireccionEntrega())) {
                throw new BusinessRuleException("La dirección del pedido no coincide con la cotización.");
            }
            delivery.revalidar(request.restauranteId(), envio);
            pedido.setTarifaDelivery(envio.tarifa());
        }
        actualizarDetalles(pedido, request.detalles());
        if (preciosConfirmados != null && pedido.getDetalles().stream().anyMatch(detalle -> {
            var precioConfirmado = preciosConfirmados.get(detalle.getPlato().getId());
            return precioConfirmado == null || precioConfirmado.compareTo(detalle.getPrecioUnitario()) != 0;
        })) {
            throw new BusinessRuleException("Cambió el precio de un plato. Revisa el carrito antes de volver a confirmar.");
        }
        Pedido guardado = pedidoRepository.save(pedido);
        pagos.sincronizarPendiente(guardado);
        return pedidoMapper.toResponse(guardado);
    }

    @Transactional(readOnly = true)
    public Page<PedidoResponseDTO> getMisPedidos(Pageable pageable) {
        Page<Pedido> page = pedidoRepository.findByClienteId(currentUser.get().getId(), pageable);
        return mapearPagina(page);
    }

    @Transactional(readOnly = true)
    public Page<PedidoResponseDTO> getMisPedidosActivos(Pageable pageable) {
        return mapearPagina(pedidoRepository.findByClienteIdAndEstadoIn(currentUser.get().getId(),
                List.of(EstadoPedido.PENDIENTE, EstadoPedido.EN_PREPARACION, EstadoPedido.LISTO), pageable));
    }

    private Page<PedidoResponseDTO> mapearPagina(Page<Pedido> page) {
        if (page.isEmpty()) return page.map(pedidoMapper::toResponse);
        var byId = pedidoRepository.findDetailedByIdIn(page.getContent().stream().map(Pedido::getId).toList())
                .stream().collect(java.util.stream.Collectors.toMap(Pedido::getId, java.util.function.Function.identity()));
        return page.map(pedido -> pedidoMapper.toResponse(byId.get(pedido.getId())));
    }

    @Transactional(readOnly = true)
    public PedidoResponseDTO getById(Long id) {
        Pedido pedido = pedidoRepository.findById(id).orElseThrow(() -> new ResourceNotFoundException("Pedido no encontrado."));
        Usuario usuario = currentUser.get();
        if (usuario.getRol() == Rol.CLIENTE) {
            // No revelar si existe un pedido de otra cuenta.
            if (!Objects.equals(pedido.getCliente().getId(), usuario.getId())) throw new ResourceNotFoundException("Pedido no encontrado.");
        } else acceso.exigirGestion(pedido.getRestaurante().getId());
        return pedidoMapper.toResponse(pedido);
    }

    @Transactional(readOnly = true)
    public Page<PedidoResponseDTO> getPendientesCocina(Pageable pageable) {
        Long restauranteId = currentUser.getRestauranteId();
        acceso.exigirGestion(restauranteId);
        Page<Long> page = pedidoRepository.findPendingIdsForKitchen(restauranteId,
                List.of(EstadoPedido.PENDIENTE, EstadoPedido.EN_PREPARACION),
                org.springframework.data.domain.PageRequest.of(pageable.getPageNumber(), pageable.getPageSize()));
        if (page.isEmpty()) return new PageImpl<>(List.of(), pageable, page.getTotalElements());
        var byId = pedidoRepository.findDetailedByIdIn(page.getContent()).stream()
                .collect(java.util.stream.Collectors.toMap(Pedido::getId, java.util.function.Function.identity()));
        return new PageImpl<>(page.getContent().stream().map(id -> pedidoMapper.toResponse(byId.get(id))).toList(),
                pageable, page.getTotalElements());
    }

    @Transactional(readOnly = true)
    public Page<PedidoResponseDTO> getColaAsistente(Long restauranteId, LocalDate dia, Pageable pageable) {
        acceso.exigirGestion(restauranteId);
        var estados = List.of(EstadoPedido.PENDIENTE, EstadoPedido.EN_PREPARACION, EstadoPedido.LISTO);
        return mapearPagina(dia == null ? pedidoRepository.findByRestauranteIdAndEstadoIn(restauranteId, estados, pageable)
                : pedidoRepository.findByRestauranteIdAndEstadoInAndFechaCreacionBetween(restauranteId, estados,
                        dia.atStartOfDay(), dia.atTime(LocalTime.MAX), pageable));
    }

    public record ResultadoEstado(Long id, PedidoResponseDTO pedido, String resultado) {}

    @Transactional
    public List<ResultadoEstado> actualizarEstadosAsistente(Long restauranteId, List<Long> ids, EstadoPedido destino) {
        acceso.exigirGestion(restauranteId);
        var resultados = new ArrayList<ResultadoEstado>();
        for (Long id : ids.stream().distinct().sorted().toList()) {
            var pedido = pedidoRepository.findByIdForUpdate(id).orElse(null);
            if (pedido == null || !restauranteId.equals(pedido.getRestaurante().getId())) {
                resultados.add(new ResultadoEstado(id, null, "No disponible en este restaurante."));
            } else if (destino == null || siguienteEstado(pedido.getEstado()) != destino) {
                resultados.add(new ResultadoEstado(id, pedidoMapper.toResponse(pedido),
                        "Sin cambio. Estado actual: " + pedido.getEstado() + "."));
            } else {
                resultados.add(new ResultadoEstado(id, guardarEstado(pedido, destino), "Actualizado."));
            }
        }
        return List.copyOf(resultados);
    }

    @Transactional
    public PedidoResponseDTO actualizarPedido(Long id, PedidoRequestDTO request) {
        Pedido pedido = buscarParaGestion(id);
        if (pedido.getEstado() != EstadoPedido.PENDIENTE || pagos.estaPagado(id)) {
            throw new BusinessRuleException("Solo puede modificar un pedido pendiente y no pagado.");
        }
        if (!pedido.getRestaurante().getId().equals(request.restauranteId())) {
            throw new BusinessRuleException("No se puede cambiar el restaurante del pedido.");
        }
        if (pedido.getTarifaDelivery() != null && (request.tipoEntrega() != TipoEntrega.DELIVERY
                || request.direccionEntrega() == null || !request.direccionEntrega().strip().equals(pedido.getDireccionEntrega()))) {
            throw new BusinessRuleException("La modalidad y dirección están asociadas a una tarifa de envío confirmada.");
        }
        aplicarModalidad(pedido, request);
        actualizarDetalles(pedido, request.detalles());
        pagos.sincronizarPendiente(pedido);
        return pedidoMapper.toResponse(pedidoRepository.save(pedido));
    }

    @Transactional
    public PedidoResponseDTO actualizarEstado(Long id, EstadoPedido nuevoEstado) {
        Pedido pedido = buscarParaGestion(id);
        if (nuevoEstado == null || nuevoEstado != siguienteEstado(pedido.getEstado())) {
            throw new BusinessRuleException("Transición de estado no válida. El pedido debe pasar por la etapa de preparación.");
        }
        return guardarEstado(pedido, nuevoEstado);
    }

    public static EstadoPedido siguienteEstado(EstadoPedido estado) {
        return switch (estado) {
            case PENDIENTE -> EstadoPedido.EN_PREPARACION;
            case EN_PREPARACION -> EstadoPedido.LISTO;
            case LISTO -> EstadoPedido.ENTREGADO;
            case ENTREGADO, CANCELADO -> null;
        };
    }

    private PedidoResponseDTO guardarEstado(Pedido pedido, EstadoPedido estado) {
        pedido.setEstado(estado);
        Pedido guardado = pedidoRepository.saveAndFlush(pedido);
        notificaciones.enviar(pedido.getCliente().getId(), "Pedido #" + pedido.getId() + ": " + estado);
        return pedidoMapper.toResponse(guardado);
    }

    /** Cancelación administrativa: conserva el historial y el registro de pago. */
    @Transactional
    public void eliminarPedido(Long id) {
        Pedido pedido = buscarParaGestion(id);
        if (pedido.getEstado() != EstadoPedido.PENDIENTE || pagos.estaPagado(id)) {
            throw new BusinessRuleException("Solo se puede cancelar un pedido pendiente y no pagado.");
        }
        cancelar(pedido);
    }

    @Transactional
    public void cancelarPedidoPropio(Long id) {
        Usuario cliente = currentUser.get();
        Pedido pedido = pedidoRepository.findByIdForUpdate(id)
                .orElseThrow(() -> new ResourceNotFoundException("Pedido no encontrado."));
        if (cliente.getRol() != Rol.CLIENTE || !Objects.equals(pedido.getCliente().getId(), cliente.getId())) {
            throw new ResourceNotFoundException("Pedido no encontrado.");
        }
        if (pedido.getEstado() == EstadoPedido.CANCELADO) return;
        validarCancelacionPropia(pedido);
        cancelar(pedido);
    }

    @Transactional(readOnly = true)
    public PedidoResponseDTO prepararCancelacionPropia(Long id) {
        var cliente = currentUser.get();
        var pedido = pedidoRepository.findById(id).orElseThrow(() -> new ResourceNotFoundException("Pedido no encontrado."));
        if (cliente.getRol() != Rol.CLIENTE || !Objects.equals(pedido.getCliente().getId(), cliente.getId())) {
            throw new ResourceNotFoundException("Pedido no encontrado.");
        }
        validarCancelacionPropia(pedido);
        return pedidoMapper.toResponse(pedido);
    }

    private void validarCancelacionPropia(Pedido pedido) {
        if (pedido.getEstado() != EstadoPedido.PENDIENTE || pagos.estaPagado(pedido.getId())) {
            throw new BusinessRuleException("Solo puedes cancelar un pedido pendiente y no pagado.");
        }
        if (pedido.getLimiteCancelacion() == null || !LocalDateTime.now(clock).isBefore(pedido.getLimiteCancelacion())) {
            throw new BusinessRuleException("El plazo para cancelar este pedido ha vencido.");
        }
    }

    private void cancelar(Pedido pedido) {
        pedido.setEstado(EstadoPedido.CANCELADO);
        pedidoRepository.saveAndFlush(pedido);
        notificaciones.enviar(pedido.getCliente().getId(), "Pedido #" + pedido.getId() + ": CANCELADO");
    }

    private Pedido buscarParaGestion(Long id) {
        Pedido pedido = pedidoRepository.findByIdForUpdate(id)
                .orElseThrow(() -> new ResourceNotFoundException("Pedido no encontrado."));
        acceso.exigirGestion(pedido.getRestaurante().getId());
        return pedido;
    }

    private void aplicarModalidad(Pedido pedido, PedidoRequestDTO request) {
        if (request.tipoEntrega() == null) throw new BusinessRuleException("La modalidad es obligatoria.");
        pedido.setTipoEntrega(request.tipoEntrega());
        pedido.setMesa(null);
        pedido.setDireccionEntrega(null);
        if (request.tipoEntrega() == TipoEntrega.DELIVERY) {
            if (!Boolean.TRUE.equals(pedido.getRestaurante().getAceptaDelivery())
                    || request.direccionEntrega() == null || request.direccionEntrega().isBlank()
                    || request.direccionEntrega().trim().length() > 255) {
                throw new BusinessRuleException("Delivery requiere estar habilitado y una dirección válida.");
            }
            pedido.setDireccionEntrega(request.direccionEntrega().trim());
        } else if (request.tipoEntrega() == TipoEntrega.SALON) {
            if (!Boolean.TRUE.equals(pedido.getRestaurante().getTieneAtencionFisica()) || request.mesaId() == null) {
                throw new BusinessRuleException("El consumo en salón requiere atención física y una mesa.");
            }
            var mesa = mesaRepository.findById(request.mesaId()).orElseThrow(() -> new ResourceNotFoundException("Mesa no encontrada."));
            if (!Boolean.TRUE.equals(mesa.getActivo()) || !mesa.getRestaurante().getId().equals(pedido.getRestaurante().getId())) {
                throw new BusinessRuleException("La mesa debe estar activa y pertenecer al restaurante.");
            }
            pedido.setMesa(mesa);
        }
    }

    private void actualizarDetalles(Pedido pedido, List<DetallePedidoRequestDTO> detalles) {
        if (detalles == null || detalles.isEmpty()) throw new BusinessRuleException("Debe seleccionar al menos un plato.");
        List<DetallePedido> nuevos = new ArrayList<>();
        BigDecimal total = BigDecimal.ZERO;
        for (DetallePedidoRequestDTO dto : detalles) {
            Plato plato = platoRepository.findById(dto.platoId()).orElseThrow(() -> new ResourceNotFoundException("Plato no encontrado."));
            if (!Objects.equals(plato.getRestauranteId(), pedido.getRestaurante().getId())) {
                throw new BusinessRuleException("El plato no pertenece al restaurante del pedido.");
            }
            if (!Boolean.TRUE.equals(plato.getDisponible())) throw new BusinessRuleException("El plato " + plato.getNombre() + " se encuentra agotado.");
            if (dto.cantidad() == null || dto.cantidad() < 1) throw new BusinessRuleException("La cantidad debe ser mayor a cero.");
            DetallePedido detalle = new DetallePedido();
            detalle.setPedido(pedido);
            detalle.setPlato(plato);
            detalle.setCantidad(dto.cantidad());
            detalle.setNombrePlatoSnapshot(plato.getNombre());
            detalle.setPrecioUnitario(plato.getPrecio());
            detalle.setNotas(dto.notas());
            detalle.setSubtotal(plato.getPrecio().multiply(BigDecimal.valueOf(dto.cantidad())));
            total = total.add(detalle.getSubtotal());
            nuevos.add(detalle);
        }
        pedido.getDetalles().clear();
        pedido.getDetalles().addAll(nuevos);
        pedido.setTotal(pedido.getTarifaDelivery() == null ? total : total.add(pedido.getTarifaDelivery()));
    }

}
