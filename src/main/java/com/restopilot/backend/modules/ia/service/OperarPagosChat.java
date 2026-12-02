package com.restopilot.backend.modules.ia.service;

import com.restopilot.backend.core.exception.ResourceNotFoundException;
import com.restopilot.backend.modules.ia.dto.ChatIAResponseDTO;
import com.restopilot.backend.modules.ia.dto.ChatIAResponseDTO.Estado;
import com.restopilot.backend.modules.ia.dto.ChatIAResponseDTO.PagoChat;
import com.restopilot.backend.modules.ia.dto.ChatIAResponseDTO.PagosChat;
import com.restopilot.backend.modules.pagos.dto.PagoRequestDTO;
import com.restopilot.backend.modules.pagos.dto.PagoResponseDTO;
import com.restopilot.backend.modules.pagos.entity.EstadoPago;
import com.restopilot.backend.modules.pagos.entity.MetodoPago;
import com.restopilot.backend.modules.pagos.repository.PagoRepository.PagoTurno;
import com.restopilot.backend.modules.pagos.service.PagoService;
import com.restopilot.backend.modules.pedidos.entity.EstadoPedido;
import com.restopilot.backend.modules.pedidos.entity.TipoEntrega;
import com.restopilot.backend.modules.pedidos.service.PedidoService;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.regex.Pattern;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
class OperarPagosChat {
    private static final Pattern PEDIDO = Pattern.compile("\\bpedido\\s+#?([1-9][0-9]{0,18})\\b");
    private static final Pattern MONTO = Pattern.compile("(?:s/\\s*|monto\\s+(?:de\\s+)?)([0-9]{1,9}(?:[.,][0-9]{1,2})?)(?![0-9.,])");
    private static final Pattern SOLES = Pattern.compile("\\b([0-9]{1,9}(?:[.,][0-9]{1,2})?) soles?\\b");
    private static final Pattern REFERENCIA = Pattern.compile("\\b(?:referencia|operacion)\\s*[:#]?\\s*([a-zA-Z0-9][a-zA-Z0-9_-]{0,99})(?![a-zA-Z0-9_-])",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    private final PagoService pagos;
    private final PedidoService pedidos;
    private final ConversacionesAgente chats;
    private final Clock reloj;

    record Registro(Long pedidoId, BigDecimal monto, MetodoPago metodo, String referencia) {}
    record Turno(ChatIAResponseDTO respuesta, Registro registro, boolean listo) {}

    Turno consultar(String original, String normalizado, UUID chat, Long restaurante, Registro anterior) {
        var texto = normalizado.replaceFirst("^¿", "");
        if (anterior != null && texto.matches("(sigamos|continuemos|retoma el pago)[.!? ]*")) {
            return preparar(restaurante, anterior);
        }
        if (texto.matches("(?s).*(sin pagar|pagos pendientes|falta cobrar|cuanto cobre|resumen de cobros|cobros del turno).*")) {
            return turno(restaurante, texto);
        }
        var pedido = PEDIDO.matcher(texto);
        Long id = pedido.find() ? numero(pedido.group(1)) : null;
        if (texto.matches("(?s).*(como se pago|como pagaron|detalle (del )?pago|ya esta pagado|ya se pago|ver pago).*")) {
            if (id == null && chat != null) id = chats.pedidoSeleccionado(chat);
            return id == null ? pregunta("¿De qué pedido quieres revisar el pago?") : detalle(restaurante, id);
        }

        boolean inicio = texto.matches("^(ya me pagaron|me pagaron|recibi el pago|registra(r)? (el )?pago|registrar cobro).*");
        var metodo = metodo(texto);
        var importe = importe(texto);
        var referencia = REFERENCIA.matcher(original);
        String codigo = referencia.find() ? referencia.group(1) : null;
        if (!inicio && (anterior == null || !texto.matches(
                "^(el |del )?pedido .*|^(fue |por |en )?(yape|plin|tarjeta|efectivo)\\b.*|^(s/|monto|referencia|operacion).*|^[0-9.,]+ soles?.*"))) return null;
        if (id == null && anterior != null) id = anterior.pedidoId();
        if (id == null && chat != null) id = chats.pedidoSeleccionado(chat);
        if (anterior != null && anterior.pedidoId() != null && id != null && !anterior.pedidoId().equals(id)) anterior = null;
        var registro = new Registro(id, importe == null && anterior != null ? anterior.monto() : importe,
                metodo == null && anterior != null ? anterior.metodo() : metodo,
                codigo == null && anterior != null && (metodo == null || metodo == anterior.metodo())
                        ? anterior.referencia() : codigo);
        return preparar(restaurante, registro);
    }

    ChatIAResponseDTO confirmar(Long restaurante, Registro registro) {
        var pedido = pedidos.getById(registro.pedidoId());
        if (!restaurante.equals(pedido.restauranteId())) throw new ResourceNotFoundException("Pedido no encontrado.");
        var resultado = pagos.registrarPago(registro.pedidoId(),
                new PagoRequestDTO(registro.monto(), registro.metodo(),
                        registro.metodo() == MetodoPago.EFECTIVO ? null : registro.referencia(), EstadoPago.PAGADO), true);
        return datos(Estado.ANSWER, resultado.getMensaje(), registro.pedidoId(),
                new PagosChat(List.of(tarjeta(resultado, pedido.tipoEntrega())), null, null, null, null, null));
    }

    private Turno preparar(Long restaurante, Registro registro) {
        if (registro.pedidoId() == null) return pendiente(registro, "¿De qué pedido recibiste el pago?");
        try {
            var pedido = pedidos.getById(registro.pedidoId());
            if (!restaurante.equals(pedido.restauranteId())) return pregunta("No encontré ese pedido en el restaurante.");
            if (pedido.estado() == EstadoPedido.CANCELADO) return pregunta("El pedido está cancelado.");
            if (pagos.estaPagado(pedido.id())) return detalle(restaurante, pedido.id());
            if (registro.monto() == null) return pendiente(registro, "¿Qué monto recibiste por el pedido #" + pedido.id()
                    + "? El saldo es S/ " + pedido.total() + ".");
            if (pedido.total().compareTo(registro.monto()) != 0) {
                return pendiente(new Registro(registro.pedidoId(), null, registro.metodo(), registro.referencia()),
                        "Recibiste S/ " + registro.monto() + " y el saldo es S/ " + pedido.total()
                        + ". Revisa el importe e indica el monto correcto.");
            }
            if (registro.metodo() == null) return pendiente(registro, "¿Fue en efectivo, por Yape, Plin o tarjeta?");
            if (registro.metodo() != MetodoPago.EFECTIVO && registro.referencia() == null) {
                return pendiente(registro, "Indícame el código de referencia del pago electrónico, por ejemplo «referencia ABC123».");
            }
            var tarjeta = new PagoChat(pedido.id(), pedido.total(), "PENDIENTE", registro.metodo().name(), null,
                    pedido.tipoEntrega().name());
            var resumen = "Registrar el pago recibido de S/ " + pedido.total() + " por " + registro.metodo()
                    + " para el pedido #" + pedido.id() + ".";
            return new Turno(datos(Estado.ANSWER, resumen, pedido.id(),
                    new PagosChat(List.of(tarjeta), null, null, null, null, null)), registro, true);
        } catch (ResourceNotFoundException | AccessDeniedException error) {
            return pregunta("No encontré ese pedido en el restaurante.");
        }
    }

    private Turno detalle(Long restaurante, Long id) {
        try {
            var pedido = pedidos.getById(id);
            if (!restaurante.equals(pedido.restauranteId())) return pregunta("No encontré ese pedido en el restaurante.");
            var pago = pagos.obtenerPagoPorPedido(id);
            var mensaje = pago.getEstado() == EstadoPago.PAGADO ? "Pago registrado para el pedido #" + id + "."
                    : "El pedido #" + id + " sigue pendiente de pago.";
            return new Turno(datos(Estado.ANSWER, mensaje, id,
                    new PagosChat(List.of(tarjeta(pago, pedido.tipoEntrega())), null, null, null, null, null)), null, false);
        } catch (ResourceNotFoundException | AccessDeniedException error) {
            return pregunta("No encontré un pago para ese pedido en el restaurante.");
        }
    }

    Turno turno(Long restaurante, String texto) {
        var fecha = LocalDate.now(reloj);
        var dia = Pattern.compile("\\b[0-9]{4}-[0-9]{2}-[0-9]{2}\\b").matcher(texto);
        try {
            if (dia.find()) fecha = LocalDate.parse(dia.group());
            else if (texto.contains("ayer")) fecha = fecha.minusDays(1);
        } catch (java.time.DateTimeException error) {
            return pregunta("Indica una fecha válida para los pagos.");
        }
        var modalidad = texto.contains("delivery") ? TipoEntrega.DELIVERY : texto.contains("salon") ? TipoEntrega.SALON
                : texto.contains("recoger") ? TipoEntrega.RECOGER : texto.contains("llevar") ? TipoEntrega.LLEVAR : null;
        var filas = pagos.consultarTurno(restaurante, fecha, modalidad);
        BigDecimal cobrado = BigDecimal.ZERO;
        BigDecimal pendiente = BigDecimal.ZERO;
        var medios = new TreeMap<String, BigDecimal>();
        for (PagoTurno fila : filas) {
            if (fila.getEstado() == EstadoPago.PAGADO) {
                cobrado = cobrado.add(fila.getMonto());
                if (fila.getMetodo() != null) medios.merge(fila.getMetodo().name(), fila.getMonto(), BigDecimal::add);
            } else pendiente = pendiente.add(fila.getMonto());
        }
        var opciones = filas.stream().filter(fila -> fila.getEstado() != EstadoPago.PAGADO).limit(20)
                .map(fila -> new PagoChat(fila.getPedidoId(), fila.getMonto(), "PENDIENTE", null, null,
                        fila.getModalidad().name())).toList();
        var resumen = "Para el " + fecha + " hay S/ " + pendiente + " pendientes y S/ " + cobrado + " registrados.";
        return new Turno(datos(Estado.ANSWER, resumen, null, new PagosChat(opciones, pendiente, cobrado,
                Map.copyOf(medios), fecha, modalidad == null ? null : modalidad.name())), null, false);
    }

    private static MetodoPago metodo(String texto) {
        for (var medio : MetodoPago.values()) {
            if (texto.matches("(?s).*\\b" + medio.name().toLowerCase(java.util.Locale.ROOT) + "\\b.*")) return medio;
        }
        return null;
    }

    private static BigDecimal importe(String texto) {
        var monto = MONTO.matcher(texto);
        if (monto.find()) return new BigDecimal(monto.group(1).replace(',', '.'));
        var soles = SOLES.matcher(texto);
        return soles.find() ? new BigDecimal(soles.group(1).replace(',', '.')) : null;
    }

    private static Long numero(String texto) {
        try { return Long.valueOf(texto); } catch (NumberFormatException error) { return null; }
    }

    private static PagoChat tarjeta(PagoResponseDTO pago, TipoEntrega entrega) {
        return new PagoChat(pago.getPedidoId(), pago.getMonto(), pago.getEstado().name(),
                pago.getMetodo() == null ? null : pago.getMetodo().name(), pago.getFechaPago(), entrega.name());
    }

    private static Turno pregunta(String texto) { return pendiente(null, texto); }

    private static Turno pendiente(Registro registro, String texto) {
        return new Turno(new ChatIAResponseDTO(Estado.CLARIFICATION_REQUIRED, texto), registro, false);
    }

    private static ChatIAResponseDTO datos(Estado estado, String texto, Long id, PagosChat pagos) {
        return new ChatIAResponseDTO(estado, texto, null, id, null, null, null, null, null, pagos);
    }
}
