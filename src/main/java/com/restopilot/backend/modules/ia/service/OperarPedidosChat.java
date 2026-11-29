package com.restopilot.backend.modules.ia.service;

import com.restopilot.backend.core.exception.ResourceNotFoundException;
import com.restopilot.backend.modules.ia.dto.ChatIAResponseDTO;
import com.restopilot.backend.modules.ia.dto.ChatIAResponseDTO.Estado;
import com.restopilot.backend.modules.ia.dto.ChatIAResponseDTO.PedidoChat;
import com.restopilot.backend.modules.ia.dto.ChatIAResponseDTO.ProductoPedido;
import com.restopilot.backend.modules.pedidos.dto.PedidoResponseDTO;
import com.restopilot.backend.modules.pedidos.entity.EstadoPedido;
import com.restopilot.backend.modules.pedidos.service.PedidoService;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
class OperarPedidosChat {
    private static final Pattern NUMERO = Pattern.compile("(?<!\\d)#?([1-9][0-9]{0,18})(?!\\d)");
    private final PedidoService pedidos;
    private final ConversacionesAgente chats;
    private final Clock reloj;

    record Cambio(List<Long> ids, EstadoPedido destino) {}
    record Turno(ChatIAResponseDTO respuesta, Cambio cambio) {}

    Turno consultar(String texto, UUID chat, Long restaurante, Cambio anterior) {
        texto = texto.replaceFirst("^¿", "").replaceAll("[.!? ]+$", "");
        if (texto.matches("(que (pedido )?(debo|deberia) atender primero|cola de pedidos|ver cola de pedidos|(muestrame|lista|ver) (los )?pedidos pendientes( de hoy)?)")) {
            return cola(restaurante, texto.endsWith("de hoy"));
        }
        if (anterior != null && texto.matches("^(quita|excluye) (el )?pedido #?[0-9]+$")) {
            var ids = numeros(texto);
            var restantes = anterior.ids().stream().filter(id -> !ids.contains(id)).toList();
            return preparar(restaurante, restantes, anterior.destino());
        }
        EstadoPedido destino = destino(texto);
        if (destino != null) {
            var ids = numeros(texto);
            if (ids.isEmpty() && chat != null) {
                var seleccionado = chats.pedidoSeleccionado(chat);
                if (seleccionado != null) ids = List.of(seleccionado);
            }
            if (ids.isEmpty()) return mensaje(Estado.CLARIFICATION_REQUIRED, "¿Qué número de pedido quieres actualizar?");
            return preparar(restaurante, ids, destino);
        }
        if (texto.matches("^(abre|ver|muestrame|elige) (el )?pedido #?[0-9]+$")) {
            var ids = numeros(texto);
            return ids.isEmpty() ? mensaje(Estado.NO_DATA, "No encontré ese pedido.") : detalle(restaurante, ids.getFirst());
        }
        int ordinal = switch (texto) {
            case "el primero", "abre el primero", "abre ese" -> 1;
            case "el segundo", "abre el segundo" -> 2;
            case "el tercero", "abre el tercero" -> 3;
            case "el cuarto", "abre el cuarto" -> 4;
            case "el quinto", "abre el quinto" -> 5;
            default -> 0;
        };
        if (chat != null && ordinal != 0) {
            var lista = chats.ultimosPedidos(chat);
            if (ordinal <= lista.size()) return detalle(restaurante, lista.get(ordinal - 1).id());
        }
        if (chat != null && texto.matches("que lleva|que incluye|como va")) {
            var id = chats.pedidoSeleccionado(chat);
            if (id != null) return detalle(restaurante, id);
        }
        return null;
    }

    Turno cola(Long restaurante, boolean soloHoy) {
        var dia = LocalDateTime.now(reloj).toLocalDate();
        var pagina = pedidos.getColaAsistente(restaurante, soloHoy ? dia : null,
                PageRequest.of(0, 12, Sort.by("fechaCreacion", "id")));
        var opciones = pagina.getContent().stream()
                .map(item -> tarjeta(item, null, null)).toList();
        if (opciones.isEmpty()) return mensaje(Estado.NO_DATA, "No encontré pedidos pendientes en la cola" + (soloHoy ? " de hoy." : "."));
        return new Turno(respuesta("Estos son los pedidos por tiempo de espera. El más antiguo es el #"
                + opciones.getFirst().id() + ".", null, opciones), null);
    }

    private Turno detalle(Long restaurante, Long id) {
        var pedido = buscar(restaurante, id);
        if (pedido == null) return mensaje(Estado.NO_DATA, "No encontré ese pedido en tu restaurante.");
        return new Turno(respuesta("El pedido #" + id + " está " + estado(pedido.estado()) + ".",
                id, List.of(tarjeta(pedido, null, null))), null);
    }

    private Turno preparar(Long restaurante, List<Long> ids, EstadoPedido destino) {
        if (ids.isEmpty()) return mensaje(Estado.CLARIFICATION_REQUIRED, "La selección quedó vacía. Indica otro pedido.");
        if (ids.size() > 20) return mensaje(Estado.CLARIFICATION_REQUIRED, "Elige hasta 20 pedidos por confirmación.");
        var elegibles = new java.util.ArrayList<Long>();
        var tarjetas = ids.stream().map(id -> {
            var pedido = buscar(restaurante, id);
            if (pedido == null) return excluido(id, "No disponible en este restaurante.");
            boolean sePuede = PedidoService.siguienteEstado(pedido.estado()) == destino;
            if (sePuede) elegibles.add(id);
            return tarjeta(pedido, sePuede ? destino : null, sePuede ? null : "El estado actual no permite ese cambio.");
        }).toList();
        var texto = elegibles.isEmpty() ? "Ningún pedido de la selección puede pasar a " + estado(destino) + "."
                : "Cambiar a " + estado(destino) + ": " + elegibles.stream().map(id -> "#" + id)
                        .collect(java.util.stream.Collectors.joining(", ")) + ". Revisa la selección antes de confirmar.";
        return new Turno(respuesta(texto, null, tarjetas),
                elegibles.isEmpty() ? null : new Cambio(List.copyOf(elegibles), destino));
    }

    ChatIAResponseDTO confirmar(Long restaurante, Cambio cambio) {
        var resultado = pedidos.actualizarEstadosAsistente(restaurante, cambio.ids(), cambio.destino());
        var tarjetas = resultado.stream().map(item -> item.pedido() == null ? excluido(item.id(), item.resultado())
                : tarjeta(item.pedido(), null, item.resultado())).toList();
        var resumen = resultado.stream().map(item -> "#" + item.id() + ": " + item.resultado())
                .collect(java.util.stream.Collectors.joining(" "));
        return respuesta(resumen, null, tarjetas);
    }

    private PedidoResponseDTO buscar(Long restaurante, Long id) {
        try {
            var resultado = pedidos.getById(id);
            return restaurante.equals(resultado.restauranteId()) ? resultado : null;
        } catch (ResourceNotFoundException | AccessDeniedException error) {
            return null;
        }
    }

    private static EstadoPedido destino(String texto) {
        if (!texto.matches("^(marca|marcar|pon|poner|pasa|pasar|inicia|iniciar).*")) return null;
        if (texto.matches(".*\\b(listo|listos)\\b.*")) return EstadoPedido.LISTO;
        if (texto.matches(".*\\b(entregado|entregados)\\b.*")) return EstadoPedido.ENTREGADO;
        if (texto.matches(".*\\bpreparacion\\b.*")) return EstadoPedido.EN_PREPARACION;
        return null;
    }

    private static List<Long> numeros(String texto) {
        try {
            return NUMERO.matcher(texto).results().map(item -> Long.valueOf(item.group(1))).distinct().toList();
        } catch (NumberFormatException error) {
            return List.of();
        }
    }

    private PedidoChat tarjeta(PedidoResponseDTO pedido, EstadoPedido destino, String resultado) {
        var espera = pedido.fechaCreacion() == null ? null
                : Math.max(0, Duration.between(pedido.fechaCreacion(), LocalDateTime.now(reloj)).toMinutes());
        return new PedidoChat(pedido.id(), pedido.restauranteNombre(), pedido.estado().name(), pedido.total(),
                pedido.detalles().stream().map(item -> new ProductoPedido(item.nombrePlatoSnapshot(), item.cantidad())).toList(),
                false, espera, destino == null ? null : destino.name(), resultado);
    }

    private static PedidoChat excluido(Long id, String explicacion) {
        return new PedidoChat(id, null, null, null, List.of(), false, null, null, explicacion);
    }

    private static ChatIAResponseDTO respuesta(String texto, Long id, List<PedidoChat> tarjetas) {
        return new ChatIAResponseDTO(Estado.ANSWER, texto, null, id, null, null, tarjetas);
    }

    private static Turno mensaje(Estado estado, String texto) {
        return new Turno(new ChatIAResponseDTO(estado, texto), null);
    }

    private static String estado(EstadoPedido estado) {
        return estado.name().toLowerCase(java.util.Locale.ROOT).replace('_', ' ');
    }
}
