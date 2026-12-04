package com.restopilot.backend.modules.ia.service;

import com.restopilot.backend.core.exception.BusinessRuleException;
import com.restopilot.backend.core.exception.ResourceNotFoundException;
import com.restopilot.backend.modules.ia.dto.ChatIAResponseDTO;
import com.restopilot.backend.modules.ia.dto.ChatIAResponseDTO.Estado;
import com.restopilot.backend.modules.ia.dto.ChatIAResponseDTO.PedidoChat;
import com.restopilot.backend.modules.ia.dto.ChatIAResponseDTO.ProductoPedido;
import com.restopilot.backend.modules.pedidos.dto.PedidoResponseDTO;
import com.restopilot.backend.modules.pedidos.entity.EstadoPedido;
import com.restopilot.backend.modules.pedidos.service.PedidoService;
import java.text.Normalizer;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Pattern;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
class SeguimientoPedidosChat {
    private static final String NUMERO = "\\s+(?:(?:numero|nro\\.?)\\s+)?#?\\s*(\\d{1,19})";
    private static final Pattern PEDIDO_NUMERO = Pattern.compile("\\bpedido" + NUMERO + "\\b");
    private static final String PREFIJO = "(?:(?:okey|ok|bueno|vale|entonces|hola|por favor)[, ]+)*";
    private static final Pattern CANCELACION = Pattern.compile(
            "^" + PREFIJO + "(?:(?:quiero|quisiera|puedes|podrias) )?(?:confirmar )?(?:cancela|cancelar) (?:mi |el )?"
                    + "(?:ultimo )?pedido(?:" + NUMERO + ")?[. !?]*$");
    private static final Pattern ESTADO = Pattern.compile(
            "^" + PREFIJO + "(?:(?:quiero|quisiera|puedes|podrias) )?"
                    + "(como va|como esta|donde va|cual es el estado de|dime el estado de|ver|revisar|consultar|mostrar|muestrame) "
                    + "(?:mi |mis |el |los )?(?:ultimo[s]? )?pedidos?(?:" + NUMERO + ")?[?!. ]*$");
    private final PedidoService pedidos;
    private final ConversacionesAgente conversaciones;

    record Turno(ChatIAResponseDTO respuesta, Long confirmarPedido) {}

    Turno consultar(String mensaje, UUID chat) {
        String texto = Normalizer.normalize(mensaje, Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "").toLowerCase(Locale.ROOT).strip().replaceFirst("^¿", "");
        boolean cancelar = CANCELACION.matcher(texto).matches()
                || texto.matches("^cancelalo[. !?]*$");
        boolean seguimiento = ESTADO.matcher(texto).matches()
                || texto.matches("^(ya esta listo|que estado tiene|ya llego)[. !?]*$");
        Integer opcion = opcion(texto);
        if (!cancelar && !seguimiento && (chat == null || opcion == null)) return null;
        var numero = PEDIDO_NUMERO.matcher(texto);
        try {
            Long elegido = numero.find() ? Long.valueOf(numero.group(1)) : null;
            if (opcion != null && chat != null) {
                var lista = conversaciones.ultimosPedidos(chat);
                if (lista.size() < 2 || opcion > lista.size()) return null;
                elegido = lista.get(opcion - 1).id();
            } else if (elegido == null && chat != null && !texto.contains("ultimo")
                    && (texto.startsWith("cancelalo") || texto.startsWith("ya ") || texto.startsWith("que estado"))) {
                elegido = conversaciones.pedidoSeleccionado(chat);
            }
            if (elegido == null && texto.contains("ultimo") && !cancelar) {
                var ultimos = pedidos.getMisPedidos(PageRequest.of(0, 1, Sort.by(Sort.Direction.DESC, "fechaCreacion", "id")));
                if (!ultimos.isEmpty()) elegido = ultimos.getContent().getFirst().id();
            }
            if (elegido == null) {
                var activos = pedidos.getMisPedidosActivos(PageRequest.of(0, 5, Sort.by(Sort.Direction.DESC, "fechaCreacion", "id")));
                if (activos.isEmpty()) return turno(Estado.NO_DATA, "No tienes pedidos activos.");
                if (activos.getTotalElements() > 1 && !texto.contains("ultimo")) {
                    return new Turno(new ChatIAResponseDTO(Estado.CLARIFICATION_REQUIRED,
                            "¿Cuál de tus pedidos quieres revisar? Puedes decirme su número.", null, null, null, null,
                            activos.getContent().stream().map(item -> tarjeta(item, false)).toList()), null);
                }
                elegido = activos.getContent().getFirst().id();
            }
            var pedido = pedidos.getById(elegido);
            if (!cancelar) {
                String mensajeEstado = pedido.estado() == EstadoPedido.CANCELADO
                        ? "Tu pedido #" + elegido + " ya se encontraba cancelado anteriormente."
                        : "Tu pedido #" + elegido + " tiene estado actual: " + estado(pedido) + ".";
                return new Turno(respuesta(pedido, mensajeEstado,
                        pedido.estado() == EstadoPedido.PENDIENTE), null);
            }
            try {
                pedido = pedidos.prepararCancelacionPropia(elegido);
            } catch (BusinessRuleException error) {
                return new Turno(respuesta(pedido, error.getMessage(), false), null);
            }
            var productos = pedido.detalles().stream()
                    .map(item -> item.cantidad() + " × " + item.nombrePlatoSnapshot()).toList();
            String resumen = "Cancelar pedido #" + elegido + " de " + pedido.restauranteNombre() + ". "
                    + String.join(", ", productos) + ". Total S/ " + pedido.total() + ". Estado " + estado(pedido) + ". "
                    + "Para cancelar el pedido, pulsa Confirmar cancelación o di «confirmo» cuando el asistente termine de hablar.";
            return new Turno(respuesta(pedido, resumen, false), elegido);
        } catch (ResourceNotFoundException | NumberFormatException error) {
            return turno(Estado.NO_DATA, "No encontré ese pedido en tu historial.");
        }
    }

    ChatIAResponseDTO cancelar(Long id) {
        pedidos.cancelarPedidoPropio(id);
        return respuesta(pedidos.getById(id), "Tu pedido #" + id + " se canceló.", false);
    }

    private static Integer opcion(String texto) {
        return switch (texto.replaceAll("[. !?]+$", "")) {
            case "el primero", "el primer pedido", "opcion uno", "opcion 1" -> 1;
            case "el segundo", "el segundo pedido", "opcion dos", "opcion 2" -> 2;
            case "el tercero", "el tercer pedido", "opcion tres", "opcion 3" -> 3;
            case "el cuarto", "opcion cuatro", "opcion 4" -> 4;
            case "el quinto", "opcion cinco", "opcion 5" -> 5;
            default -> null;
        };
    }

    private static ChatIAResponseDTO respuesta(PedidoResponseDTO pedido, String mensaje, boolean cancelable) {
        return new ChatIAResponseDTO(Estado.ANSWER, mensaje, null, pedido.id(), null, null,
                List.of(tarjeta(pedido, cancelable)));
    }

    private static PedidoChat tarjeta(PedidoResponseDTO pedido, boolean cancelable) {
        return new PedidoChat(pedido.id(), pedido.restauranteNombre(), pedido.estado().name(), pedido.total(),
                pedido.detalles().stream().map(item -> new ProductoPedido(item.nombrePlatoSnapshot(),
                        item.cantidad())).toList(), cancelable);
    }

    private static String estado(PedidoResponseDTO pedido) {
        return pedido.estado().name().toLowerCase(Locale.ROOT).replace('_', ' ');
    }

    private static Turno turno(Estado estado, String mensaje) {
        return new Turno(new ChatIAResponseDTO(estado, mensaje), null);
    }
}
