package com.restopilot.backend.modules.ia.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.restopilot.backend.modules.reportes.dto.EstadoPagosDTO;
import com.restopilot.backend.modules.reportes.dto.TipoReporte;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;

public record ChatIAResponseDTO(Estado estado, String mensaje, DatosReporte datos,
                                @JsonInclude(JsonInclude.Include.NON_NULL) Long pedidoId,
                                @JsonInclude(JsonInclude.Include.NON_EMPTY) List<OpcionRestaurante> restaurantes,
                                @JsonInclude(JsonInclude.Include.NON_EMPTY) List<OpcionHorario> horarios,
                                @JsonInclude(JsonInclude.Include.NON_EMPTY) List<PedidoChat> pedidos,
                                @JsonInclude(JsonInclude.Include.NON_EMPTY) List<ReservaChat> reservas,
                                @JsonInclude(JsonInclude.Include.NON_EMPTY) List<PlatoChat> platos,
                                @JsonInclude(JsonInclude.Include.NON_NULL) PagosChat pagos,
                                @JsonInclude(JsonInclude.Include.NON_NULL) TurnoChat turno,
                                @JsonInclude(JsonInclude.Include.NON_NULL) CarritoChat carrito,
                                @JsonInclude(JsonInclude.Include.NON_NULL) ComparacionChat comparacion,
                                @JsonInclude(JsonInclude.Include.NON_NULL) BloqueosChat bloqueos,
                                @JsonInclude(JsonInclude.Include.NON_EMPTY) List<AvisoChat> avisos) {
    public ChatIAResponseDTO(Estado estado, String mensaje, DatosReporte datos, Long pedidoId,
                            List<OpcionRestaurante> restaurantes, List<OpcionHorario> horarios,
                            List<PedidoChat> pedidos, List<ReservaChat> reservas, List<PlatoChat> platos,
                            PagosChat pagos, TurnoChat turno, CarritoChat carrito, ComparacionChat comparacion,
                            BloqueosChat bloqueos) {
        this(estado, mensaje, datos, pedidoId, restaurantes, horarios, pedidos, reservas, platos, pagos, turno, carrito,
                comparacion, bloqueos, null);
    }

    public record AvisoChat(String tipo, int minutos, java.time.LocalDateTime venceEn, boolean activa, List<Long> casos) {}
    public ChatIAResponseDTO(Estado estado, String mensaje, DatosReporte datos, Long pedidoId,
                            List<OpcionRestaurante> restaurantes, List<OpcionHorario> horarios,
                            List<PedidoChat> pedidos, List<ReservaChat> reservas, List<PlatoChat> platos,
                            PagosChat pagos, TurnoChat turno, CarritoChat carrito, ComparacionChat comparacion) {
        this(estado, mensaje, datos, pedidoId, restaurantes, horarios, pedidos, reservas, platos, pagos, turno, carrito, comparacion, null);
    }

    public record FranjaChat(LocalTime inicio, LocalTime fin, Integer mesa, String zona) {}
    public record BloqueosChat(LocalDate fecha, List<FranjaChat> bloqueados, List<FranjaChat> cambio,
                                List<String> reservasExistentes) {}
    public ChatIAResponseDTO(Estado estado, String mensaje, DatosReporte datos, Long pedidoId,
                            List<OpcionRestaurante> restaurantes, List<OpcionHorario> horarios,
                            List<PedidoChat> pedidos, List<ReservaChat> reservas, List<PlatoChat> platos,
                            PagosChat pagos, TurnoChat turno, CarritoChat carrito) {
        this(estado, mensaje, datos, pedidoId, restaurantes, horarios, pedidos, reservas, platos, pagos, turno, carrito, null);
    }

    public record ComparacionChat(PeriodoChat actual, PeriodoChat anterior, String canal, boolean almuerzo) {}
    public record PeriodoChat(java.time.LocalDateTime inicio, java.time.LocalDateTime fin, java.math.BigDecimal ventas,
                              long pedidos, Long reservas, java.math.BigDecimal ticket, Map<String, Long> franjas,
                              Map<String, Long> canales, Map<String, Long> platos,
                              List<RegistroComparacion> registros) {}
    public record RegistroComparacion(Long id, String tipo, java.time.LocalDateTime fecha, String estado) {}
    public record DeliveryChat(List<String> distritos, String direccion, String distrito,
                               java.math.BigDecimal envio, java.math.BigDecimal total) {}
    public record LineaCarrito(Long platoId, String nombre, int cantidad, java.math.BigDecimal precio) {}
    public record CarritoChat(Long restauranteId, List<LineaCarrito> lineas, java.math.BigDecimal subtotal,
                              Long pedidoAnteriorId, List<String> cambios, boolean puedeCombinar, DeliveryChat delivery) {
        public CarritoChat(Long restauranteId, List<LineaCarrito> lineas, java.math.BigDecimal subtotal,
                           Long pedidoAnteriorId, List<String> cambios, boolean puedeCombinar) {
            this(restauranteId, lineas, subtotal, pedidoAnteriorId, cambios, puedeCombinar, null);
        }
        public CarritoChat(Long restauranteId, List<LineaCarrito> lineas, java.math.BigDecimal subtotal) {
            this(restauranteId, lineas, subtotal, null, List.of(), false);
        }
    }

    public ChatIAResponseDTO(Estado estado, String mensaje, DatosReporte datos, Long pedidoId,
                             List<OpcionRestaurante> restaurantes, List<OpcionHorario> horarios,
                             List<PedidoChat> pedidos, List<ReservaChat> reservas, List<PlatoChat> platos,
                             PagosChat pagos, TurnoChat turno) {
        this(estado, mensaje, datos, pedidoId, restaurantes, horarios, pedidos, reservas, platos, pagos, turno, null);
    }

    public record TurnoChat(LocalDate fecha, java.time.LocalDateTime consultadoEn) {}

    public ChatIAResponseDTO(Estado estado, String mensaje, DatosReporte datos, Long pedidoId,
                             List<OpcionRestaurante> restaurantes, List<OpcionHorario> horarios,
                             List<PedidoChat> pedidos, List<ReservaChat> reservas, List<PlatoChat> platos,
                             PagosChat pagos) {
        this(estado, mensaje, datos, pedidoId, restaurantes, horarios, pedidos, reservas, platos, pagos, null);
    }

    public record PagoChat(Long pedidoId, java.math.BigDecimal monto, String estado, String metodo,
                           java.time.LocalDateTime registradoEn, String modalidad) {}
    public record PagosChat(List<PagoChat> pedidos, java.math.BigDecimal pendiente, java.math.BigDecimal cobrado,
                            Map<String, java.math.BigDecimal> cobradoPorMedio, LocalDate fecha, String modalidad) {}

    public ChatIAResponseDTO(Estado estado, String mensaje, DatosReporte datos, Long pedidoId,
                             List<OpcionRestaurante> restaurantes, List<OpcionHorario> horarios,
                             List<PedidoChat> pedidos, List<ReservaChat> reservas, List<PlatoChat> platos) {
        this(estado, mensaje, datos, pedidoId, restaurantes, horarios, pedidos, reservas, platos, null);
    }

    public record PlatoChat(Long id, String nombre, String categoria, java.math.BigDecimal precio,
                            Boolean disponible, Boolean destino, String motivo,
                            Long restauranteId, String ingredientes, String alergenos) {
        public PlatoChat(Long id, String nombre, String categoria, java.math.BigDecimal precio,
                        Boolean disponible, Boolean destino, String motivo) {
            this(id, nombre, categoria, precio, disponible, destino, motivo, null, null, null);
        }
    }

    public ChatIAResponseDTO(Estado estado, String mensaje, DatosReporte datos, Long pedidoId,
                             List<OpcionRestaurante> restaurantes, List<OpcionHorario> horarios,
                             List<PedidoChat> pedidos, List<ReservaChat> reservas) {
        this(estado, mensaje, datos, pedidoId, restaurantes, horarios, pedidos, reservas, null);
    }

    public record ReservaChat(Long id, String restaurante, LocalDate fecha, LocalTime hora,
                              Integer personas, String estado, boolean seleccionada, boolean cancelable,
                              String cliente, java.time.LocalDateTime llegada, boolean puedeLlegar, boolean puedeCompletar) {
        public ReservaChat(Long id, String restaurante, LocalDate fecha, LocalTime hora, Integer personas,
                           String estado, boolean seleccionada, boolean cancelable) {
            this(id, restaurante, fecha, hora, personas, estado, seleccionada, cancelable, null, null, false, false);
        }
    }

    public ChatIAResponseDTO(Estado estado, String mensaje, DatosReporte datos, Long pedidoId,
                             List<OpcionRestaurante> restaurantes, List<OpcionHorario> horarios,
                             List<PedidoChat> pedidos) {
        this(estado, mensaje, datos, pedidoId, restaurantes, horarios, pedidos, null);
    }

    public record ProductoPedido(String nombre, Integer cantidad) {}
    public record PedidoChat(Long id, String restaurante, String estado, java.math.BigDecimal total,
                             List<ProductoPedido> productos, boolean cancelable,
                             Long minutosEspera, String destino, String resultado) {
        public PedidoChat(Long id, String restaurante, String estado, java.math.BigDecimal total,
                          List<ProductoPedido> productos, boolean cancelable) {
            this(id, restaurante, estado, total, productos, cancelable, null, null, null);
        }
    }

    public ChatIAResponseDTO(Estado estado, String mensaje, DatosReporte datos, Long pedidoId,
                             List<OpcionRestaurante> restaurantes, List<OpcionHorario> horarios) {
        this(estado, mensaje, datos, pedidoId, restaurantes, horarios, null);
    }

    public record OpcionHorario(LocalDate fecha, LocalTime hora) {}

    public ChatIAResponseDTO(Estado estado, String mensaje, DatosReporte datos, Long pedidoId,
                             List<OpcionRestaurante> restaurantes) {
        this(estado, mensaje, datos, pedidoId, restaurantes, null);
    }

    public record OpcionRestaurante(Long id, String nombre,
                                    @JsonInclude(JsonInclude.Include.NON_NULL) String motivo,
                                    @JsonInclude(JsonInclude.Include.NON_NULL) String criterio,
                                    boolean hayMas) {
        public OpcionRestaurante(Long id, String nombre) { this(id, nombre, null, null, false); }
    }

    public ChatIAResponseDTO(Estado estado, String mensaje, DatosReporte datos, Long pedidoId) {
        this(estado, mensaje, datos, pedidoId, null);
    }

    public ChatIAResponseDTO(Estado estado, String mensaje, DatosReporte datos) {
        this(estado, mensaje, datos, null);
    }

    public ChatIAResponseDTO(Estado estado, String mensaje) {
        this(estado, mensaje, null);
    }

    public enum Estado {
        ANSWER, CLARIFICATION_REQUIRED, NO_DATA
    }

    public record DatosReporte(
            TipoReporte tipo,
            LocalDate fechaInicio,
            LocalDate fechaFin,
            String unidad,
            String moneda,
            List<String> platosMasVendidos,
            EstadoPagosDTO estadoPagos,
            @JsonInclude(JsonInclude.Include.NON_NULL) Map<String, Integer> horariosMayorDemanda,
            @JsonInclude(JsonInclude.Include.NON_NULL) Integer pedidosAtendidos,
            @JsonInclude(JsonInclude.Include.NON_NULL) Integer reservasCompletadas,
            @JsonInclude(JsonInclude.Include.NON_NULL) Integer volumenAtenciones
    ) {
        public DatosReporte(TipoReporte tipo, LocalDate fechaInicio, LocalDate fechaFin,
                            String unidad, String moneda, List<String> platosMasVendidos,
                            EstadoPagosDTO estadoPagos) {
            this(tipo, fechaInicio, fechaFin, unidad, moneda, platosMasVendidos, estadoPagos,
                    null, null, null, null);
        }
    }
}
