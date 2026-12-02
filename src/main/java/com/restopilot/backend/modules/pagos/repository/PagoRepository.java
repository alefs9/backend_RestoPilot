package com.restopilot.backend.modules.pagos.repository;

import com.restopilot.backend.modules.pagos.entity.Pago;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface PagoRepository extends JpaRepository<Pago, Long> {

    interface PagoTurno {
        Long getPedidoId();
        java.math.BigDecimal getMonto();
        com.restopilot.backend.modules.pagos.entity.EstadoPago getEstado();
        com.restopilot.backend.modules.pagos.entity.MetodoPago getMetodo();
        java.time.LocalDateTime getFechaPago();
        com.restopilot.backend.modules.pedidos.entity.TipoEntrega getModalidad();
    }

    @org.springframework.data.jpa.repository.Query("""
            select pedido.id as pedidoId, pedido.total as monto, pago.estado as estado,
                   pago.metodo as metodo, pago.fechaPago as fechaPago, pedido.tipoEntrega as modalidad
            from Pedido pedido left join Pago pago on pago.pedidoId = pedido.id
            where pedido.restaurante.id = :restaurante and pedido.estado <> 'CANCELADO'
              and pedido.fechaCreacion >= :desde and pedido.fechaCreacion < :hasta
              and (:modalidad is null or pedido.tipoEntrega = :modalidad)
            order by pedido.fechaCreacion asc, pedido.id asc
            """)
    java.util.List<PagoTurno> consultarTurno(Long restaurante, java.time.LocalDateTime desde,
            java.time.LocalDateTime hasta, com.restopilot.backend.modules.pedidos.entity.TipoEntrega modalidad);

    Optional<Pago> findByPedidoId(Long pedidoId);

    boolean existsByPedidoId(Long pedidoId);
}