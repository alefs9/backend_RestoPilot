package com.restopilot.backend.modules.reportes.repository;

import com.restopilot.backend.modules.pedidos.entity.Pedido;
import com.restopilot.backend.modules.pagos.entity.Pago;
import com.restopilot.backend.modules.reservas.entity.Reserva;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

public interface ReporteRepository extends Repository<Pedido, Long> {
    @Query("""
            select p.fechaCreacion, p.tipoEntrega, pg.monto, pg.fechaPago, p.id, p.estado
            from Pedido p left join Pago pg on pg.pedidoId = p.id
                and pg.estado = com.restopilot.backend.modules.pagos.entity.EstadoPago.PAGADO
            where p.restaurante.id = :restauranteId and p.fechaCreacion >= :inicio and p.fechaCreacion < :fin
                and p.estado <> com.restopilot.backend.modules.pedidos.entity.EstadoPedido.CANCELADO
            order by p.fechaCreacion desc, p.id desc
            """)
    List<Object[]> pedidosParaComparar(Long restauranteId, LocalDateTime inicio, LocalDateTime fin);

    @Query("""
            select r.fecha, r.horaInicio, r.id, r.estado from Reserva r where r.restaurante.id = :restauranteId
                and r.fecha between :inicio and :fin
                and r.estado <> com.restopilot.backend.modules.reservas.entity.EstadoReserva.CANCELADA
            order by r.fecha desc, r.horaInicio desc, r.id desc
            """)
    List<Object[]> reservasParaComparar(Long restauranteId, LocalDate inicio, LocalDate fin);

    @Query("""
            select d.pedido.fechaCreacion, d.pedido.tipoEntrega, d.nombrePlatoSnapshot, d.cantidad
            from DetallePedido d where d.pedido.restaurante.id = :restauranteId
                and d.pedido.fechaCreacion >= :inicio and d.pedido.fechaCreacion < :fin
                and d.pedido.estado = com.restopilot.backend.modules.pedidos.entity.EstadoPedido.ENTREGADO
            """)
    List<Object[]> platosParaComparar(Long restauranteId, LocalDateTime inicio, LocalDateTime fin);

    @Query("select count(p), " +
            "coalesce(sum(case when p.estado = com.restopilot.backend.modules.pedidos.entity.EstadoPedido.ENTREGADO then 1 else 0 end), 0), " +
            "coalesce(sum(case when p.estado <> com.restopilot.backend.modules.pedidos.entity.EstadoPedido.CANCELADO then 1 else 0 end), 0) " +
            "from Pedido p where p.restaurante.id = :restauranteId and p.fechaCreacion >= :inicio and p.fechaCreacion < :fin")
    List<Object[]> resumenPedidos(Long restauranteId, LocalDateTime inicio, LocalDateTime fin);

    @Query("select count(r), " +
            "coalesce(sum(case when r.estado = com.restopilot.backend.modules.reservas.entity.EstadoReserva.COMPLETADA then 1 else 0 end), 0) " +
            "from Reserva r where r.restaurante.id = :restauranteId and r.fecha between :inicio and :fin")
    List<Object[]> resumenReservas(Long restauranteId, LocalDate inicio, LocalDate fin);
    @Query("select count(p) from Pedido p where p.restaurante.id = :restauranteId and p.fechaCreacion >= :inicio and p.fechaCreacion < :fin")
    long contarPedidos(Long restauranteId, LocalDateTime inicio, LocalDateTime fin);

    @Query("select count(r) from Reserva r where r.restaurante.id = :restauranteId and r.fecha between :inicio and :fin")
    long contarReservas(Long restauranteId, LocalDate inicio, LocalDate fin);

    @Query("select d.nombrePlatoSnapshot, sum(d.cantidad) from DetallePedido d where d.pedido.restaurante.id = :restauranteId and d.pedido.fechaCreacion >= :inicio and d.pedido.fechaCreacion < :fin and d.pedido.estado = com.restopilot.backend.modules.pedidos.entity.EstadoPedido.ENTREGADO group by d.nombrePlatoSnapshot order by sum(d.cantidad) desc, d.nombrePlatoSnapshot asc")
    List<Object[]> platosVendidos(Long restauranteId, LocalDateTime inicio, LocalDateTime fin);

    @Query("select hour(p.fechaCreacion), count(p) from Pedido p where p.restaurante.id = :restauranteId and p.fechaCreacion >= :inicio and p.fechaCreacion < :fin and p.estado <> com.restopilot.backend.modules.pedidos.entity.EstadoPedido.CANCELADO group by hour(p.fechaCreacion) order by hour(p.fechaCreacion)")
    List<Object[]> demanda(Long restauranteId, LocalDateTime inicio, LocalDateTime fin);

    @Query("select count(p) from Pedido p where p.restaurante.id = :restauranteId and p.fechaCreacion >= :inicio and p.fechaCreacion < :fin and p.estado = com.restopilot.backend.modules.pedidos.entity.EstadoPedido.ENTREGADO")
    long pedidosAtendidos(Long restauranteId, LocalDateTime inicio, LocalDateTime fin);

    @Query("select count(r) from Reserva r where r.restaurante.id = :restauranteId and r.fecha between :inicio and :fin and r.estado = com.restopilot.backend.modules.reservas.entity.EstadoReserva.COMPLETADA")
    long reservasAtendidas(Long restauranteId, LocalDate inicio, LocalDate fin);

    @Query("select r from Reserva r join fetch r.mesa where r.restaurante.id = :restauranteId and r.fecha between :inicio and :fin and r.mesa.activo = true and r.estado in (com.restopilot.backend.modules.reservas.entity.EstadoReserva.CONFIRMADA, com.restopilot.backend.modules.reservas.entity.EstadoReserva.COMPLETADA)")
    List<Reserva> ocupacion(Long restauranteId, LocalDate inicio, LocalDate fin);

    @Query("select pg from Pago pg, Pedido p where pg.pedidoId = p.id and p.restaurante.id = :restauranteId and p.fechaCreacion >= :inicio and p.fechaCreacion < :fin and p.estado <> com.restopilot.backend.modules.pedidos.entity.EstadoPedido.CANCELADO")
    List<Pago> pagos(Long restauranteId, LocalDateTime inicio, LocalDateTime fin);

    @Query("select count(p) from Pedido p where p.restaurante.id = :restauranteId and p.fechaCreacion >= :inicio and p.fechaCreacion < :fin and p.estado <> com.restopilot.backend.modules.pedidos.entity.EstadoPedido.CANCELADO")
    long pedidosNoCancelados(Long restauranteId, LocalDateTime inicio, LocalDateTime fin);
}
