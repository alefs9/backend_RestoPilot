package com.restopilot.backend.modules.ia.service;

import com.restopilot.backend.core.exception.BusinessRuleException;
import com.restopilot.backend.core.exception.ResourceNotFoundException;
import com.restopilot.backend.modules.ia.dto.ChatIAResponseDTO;
import com.restopilot.backend.modules.ia.dto.ChatIAResponseDTO.Estado;
import com.restopilot.backend.modules.ia.dto.ChatIAResponseDTO.ReservaChat;
import com.restopilot.backend.modules.reservas.dto.ReservaResponseDTO;
import com.restopilot.backend.modules.reservas.entity.EstadoReserva;
import com.restopilot.backend.modules.reservas.service.AtencionReservaService;
import com.restopilot.backend.modules.reservas.service.ReservaService;
import com.restopilot.backend.security.AccesoRestaurante;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
class OperarReservasChat {
    private static final Pattern POR_HORA = Pattern.compile("^(?:abre )?la de las? ([a-z]+|[0-9]{1,2})(?::([0-9]{2}))?$");
    private static final Pattern NUMERO = Pattern.compile("\\breserva\\s+#?([1-9][0-9]{0,18})\\b");
    private final ReservaService reservas;
    private final AtencionReservaService atencion;
    private final ConversacionesAgente chats;
    private final AccesoRestaurante acceso;
    private final Clock reloj;

    enum Accion { LLEGADA, COMPLETAR }
    record Turno(ChatIAResponseDTO respuesta, Long id, Accion accion) {}

    Turno consultar(String mensaje, UUID chat, Long restaurante) {
        var texto = mensaje.replaceFirst("^¿", "").replaceAll("[.!? ]+$", "");
        if (texto.matches("(quien|quienes) llega[n]? (en )?la proxima hora")) return agenda(restaurante, true);
        if (texto.matches("(ver |muestrame |abre )?(la )?agenda( de (reservas|hoy))?|(ver |muestrame )?(las )?proximas reservas")) {
            return agenda(restaurante, false);
        }
        Accion accion = texto.matches("^(registra|registrar|marca) (la )?llegada.*|^ya llego( ese grupo)?$")
                ? Accion.LLEGADA : texto.matches("^(completa|completar|finaliza|finalizar) (la )?reserva.*|^ya terminaron$")
                    ? Accion.COMPLETAR : null;
        var numero = NUMERO.matcher(texto);
        int ordinal = switch (texto) {
            case "la primera", "abre la primera" -> 1;
            case "la segunda", "abre la segunda" -> 2;
            case "la tercera", "abre la tercera" -> 3;
            case "la cuarta", "abre la cuarta" -> 4;
            case "la quinta", "abre la quinta" -> 5;
            default -> 0;
        };
        var porHora = POR_HORA.matcher(texto);
        boolean buscaHora = porHora.matches();
        if (accion == null && ordinal == 0 && !buscaHora && !texto.matches("^(ver|abre|elige|muestrame) (la )?reserva #?[0-9]+$")) {
            return null;
        }
        try {
            Long id = numero.find() ? Long.valueOf(numero.group(1)) : null;
            if (buscaHora && chat != null) {
                var token = porHora.group(1);
                var palabras = List.of("cero", "una", "dos", "tres", "cuatro", "cinco", "seis",
                        "siete", "ocho", "nueve", "diez", "once", "doce");
                int hora = token.matches("[0-9]+") ? Integer.parseInt(token) : palabras.indexOf(token);
                int minuto = porHora.group(2) == null ? 0 : Integer.parseInt(porHora.group(2));
                if (hora < 0 || hora > 23 || minuto > 59) {
                    return mensaje(Estado.CLARIFICATION_REQUIRED, "Indica la hora o el número de la reserva.");
                }
                var opciones = chats.ultimasReservas(chat).stream().filter(reserva -> reserva.hora().getMinute() == minuto
                        && (reserva.hora().getHour() == hora || hora >= 1 && hora <= 12
                                && reserva.hora().getHour() % 12 == hora % 12)).toList();
                if (opciones.size() > 1) return new Turno(respuesta("Hay varias reservas a esa hora. ¿Cuál eliges?", opciones), null, null);
                if (opciones.isEmpty()) return mensaje(Estado.NO_DATA, "No encontré esa hora en la agenda mostrada.");
                id = opciones.getFirst().id();
            } else if (ordinal > 0) {
                if (chat == null) return null;
                var opciones = chats.ultimasReservas(chat);
                if (ordinal > opciones.size()) return null;
                id = opciones.get(ordinal - 1).id();
            } else if (id == null && accion != null && chat != null) {
                id = chats.reservaSeleccionada(chat);
            }
            if (id == null) return mensaje(Estado.CLARIFICATION_REQUIRED, "Indica el número de la reserva o abre la agenda.");
            var reserva = buscar(restaurante, id);
            if (accion == null) return detalle(reserva, "Esta es la reserva #" + id + ".");
            if (accion == Accion.LLEGADA && reserva.llegadaRegistradaEn() != null) return llegadaExistente(reserva);
            if (accion == Accion.COMPLETAR && reserva.estado() == EstadoReserva.COMPLETADA) {
                return detalle(reserva, "La reserva ya está completada.");
            }
            if (accion == Accion.LLEGADA ? !reserva.puedeRegistrarLlegada() : !reserva.puedeCompletar()) {
                return detalle(reserva, "La reserva todavía no admite esa acción. Revisa su estado y hora.");
            }
            var textoAccion = accion == Accion.LLEGADA ? "Registrar llegada" : "Completar atención";
            var resumen = textoAccion + " de la reserva #" + reserva.id() + " de " + reserva.clienteNombre()
                    + " para " + reserva.numeroComensales() + " personas, el " + reserva.fecha()
                    + " a las " + reserva.horaInicio() + ".";
            return new Turno(respuesta(resumen, List.of(tarjeta(reserva, true))), id, accion);
        } catch (ResourceNotFoundException | BusinessRuleException | NumberFormatException error) {
            return mensaje(Estado.NO_DATA, "No encontré esa reserva en el restaurante.");
        }
    }

    ChatIAResponseDTO confirmar(Long restaurante, Long id, Accion accion) {
        var actual = buscar(restaurante, id);
        if (accion == Accion.LLEGADA && actual.llegadaRegistradaEn() != null) return llegadaExistente(actual).respuesta();
        if (accion == Accion.COMPLETAR && actual.estado() == EstadoReserva.COMPLETADA) {
            return detalle(actual, "La reserva ya está completada.").respuesta();
        }
        var resultado = accion == Accion.LLEGADA ? atencion.registrarLlegada(id, true) : atencion.completar(id, true);
        return respuesta(resultado.mensaje(), List.of(tarjeta(resultado, true)));
    }

    Turno agenda(Long restaurante, boolean proximaHora) {
        acceso.exigirGestion(restaurante);
        var ahora = LocalDateTime.now(reloj);
        var hasta = ahora.plusHours(1);
        var fechas = hasta.toLocalDate().equals(ahora.toLocalDate()) || !proximaHora
                ? Stream.of(ahora.toLocalDate()) : Stream.of(ahora.toLocalDate(), hasta.toLocalDate());
        var opciones = fechas.flatMap(fecha -> reservas.obtenerReservasRestaurante(fecha, null).stream())
                .filter(reserva -> restaurante.equals(reserva.restauranteId()))
                .filter(reserva -> reserva.estado() == EstadoReserva.PENDIENTE || reserva.estado() == EstadoReserva.CONFIRMADA)
                .filter(reserva -> {
                    var hora = reserva.fecha().atTime(reserva.horaInicio());
                    return !proximaHora || !hora.isBefore(ahora) && !hora.isAfter(hasta);
                })
                .sorted(Comparator.comparing(ReservaResponseDTO::fecha).thenComparing(ReservaResponseDTO::horaInicio))
                .limit(12).map(reserva -> tarjeta(reserva, false)).toList();
        if (opciones.isEmpty()) return mensaje(Estado.NO_DATA,
                proximaHora ? "No hay reservas en la próxima hora." : "No hay reservas activas para hoy.");
        return new Turno(respuesta(proximaHora ? "Estas reservas están previstas para la próxima hora."
                : "Estas son las reservas activas de hoy. Puedes abrir una por su número.", opciones), null, null);
    }

    private ReservaResponseDTO buscar(Long restaurante, Long id) {
        acceso.exigirGestion(restaurante);
        var reserva = reservas.obtenerReservaPorId(id);
        if (!restaurante.equals(reserva.restauranteId())) throw new ResourceNotFoundException("Reserva no encontrada.");
        return reserva;
    }

    private static Turno llegadaExistente(ReservaResponseDTO reserva) {
        return detalle(reserva, "La llegada ya se registró a las " + reserva.llegadaRegistradaEn().toLocalTime() + ".");
    }

    private static Turno detalle(ReservaResponseDTO reserva, String texto) {
        return new Turno(respuesta(texto, List.of(tarjeta(reserva, true))), null, null);
    }

    private static Turno mensaje(Estado estado, String texto) {
        return new Turno(new ChatIAResponseDTO(estado, texto), null, null);
    }

    private static ChatIAResponseDTO respuesta(String texto, List<ReservaChat> reservas) {
        return new ChatIAResponseDTO(Estado.ANSWER, texto, null, null, null, null, null, reservas);
    }

    private static ReservaChat tarjeta(ReservaResponseDTO reserva, boolean seleccionada) {
        return new ReservaChat(reserva.id(), reserva.restauranteNombre(), reserva.fecha(), reserva.horaInicio(),
                reserva.numeroComensales(), reserva.estado().name().toLowerCase(Locale.ROOT), seleccionada, false,
                reserva.clienteNombre(), reserva.llegadaRegistradaEn(), reserva.puedeRegistrarLlegada(), reserva.puedeCompletar());
    }
}
