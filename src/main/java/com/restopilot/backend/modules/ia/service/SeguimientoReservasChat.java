package com.restopilot.backend.modules.ia.service;

import com.restopilot.backend.core.exception.BusinessRuleException;
import com.restopilot.backend.core.exception.ResourceNotFoundException;
import com.restopilot.backend.modules.ia.dto.ChatIAResponseDTO;
import com.restopilot.backend.modules.ia.dto.ChatIAResponseDTO.Estado;
import com.restopilot.backend.modules.ia.dto.ChatIAResponseDTO.ReservaChat;
import com.restopilot.backend.modules.reservas.dto.ReservaResponseDTO;
import com.restopilot.backend.modules.reservas.entity.EstadoReserva;
import com.restopilot.backend.modules.reservas.service.ReservaService;
import java.text.Normalizer;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Pattern;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
class SeguimientoReservasChat {
    private static final Pattern NUMERO = Pattern.compile("\\breserva\\s+#?(\\d{1,19})\\b");
    private final ReservaService reservas;
    private final ConversacionesAgente conversaciones;
    private final Clock reloj;

    record Turno(ChatIAResponseDTO respuesta, Long confirmarReserva) {}

    Turno consultar(String mensaje, UUID chat) {
        var texto = Normalizer.normalize(mensaje, Normalizer.Form.NFD).replaceAll("\\p{M}", "")
                .toLowerCase(Locale.ROOT).strip().replaceFirst("^¿", "").replaceAll("[.?! ]+$", "");
        var numero = NUMERO.matcher(texto);
        int posicion = switch (texto) {
            case "la primera", "primera", "opcion 1" -> 1;
            case "la segunda", "segunda", "opcion 2" -> 2;
            case "la tercera", "tercera", "opcion 3" -> 3;
            case "la cuarta", "cuarta", "opcion 4" -> 4;
            case "la quinta", "quinta", "opcion 5" -> 5;
            default -> 0;
        };
        var prefijo = "(?:(?:okey|ok|bueno|vale|entonces|hola|por favor)[, ]+)*";
        boolean cancelar = texto.matches("^" + prefijo + "(?:(?:quiero|quisiera|puedes|podrias) )?(cancela|cancelar) (mi |la |esa )?(proxima |ultima )?reserva( #?\\d{1,19})?$")
                || texto.equals("cancelala");
        boolean consultar = texto.matches("^" + prefijo + "(?:(?:(?:quiero|quisiera|puedes|podrias) )?(?:ver |revisar |consultar |mostrar |mostrarme |muestrame |como va |que estado tiene |cual es el estado de ))(mi |mis |la |las )?(proxima[s]? |ultima[s]? |ultimo )?reservas?( #?\\d{1,19})?$")
                || texto.matches("^" + prefijo + "(?:(mi |mis |la |las )(proxima[s]? |ultima[s]? |ultimo )?reservas?( #?\\d{1,19})?|reserva #?\\d{1,19})$");
        if (!cancelar && !consultar && posicion == 0) return null;
        try {
            Long id = numero.find() ? Long.valueOf(numero.group(1)) : null;
            var anteriores = chat == null || (posicion == 0 && !texto.equals("cancelala"))
                    ? List.<ReservaChat>of() : conversaciones.ultimasReservas(chat);
            if (posicion > 0) {
                if (posicion > anteriores.size() || anteriores.size() < 2) return null;
                var elegida = anteriores.get(posicion - 1);
                id = elegida.id();
                cancelar = !elegida.seleccionada() && elegida.cancelable();
            } else if (texto.equals("cancelala")) {
                id = anteriores.stream().filter(ReservaChat::seleccionada).findFirst().map(ReservaChat::id).orElse(null);
                if (id == null) return null;
            }
            if (id == null && !cancelar && texto.matches(".*\\bultim[oa]s?\\b.*")) {
                var todas = reservas.obtenerMisReservas().stream()
                        .sorted(Comparator.comparing(ReservaResponseDTO::fecha)
                                .thenComparing(ReservaResponseDTO::horaInicio)
                                .thenComparing(ReservaResponseDTO::id).reversed())
                        .toList();
                if (todas.isEmpty()) return sinDatos("Todavía no tienes reservas.");
                var reciente = todas.getFirst();
                boolean cancelable = (reciente.estado() == EstadoReserva.PENDIENTE || reciente.estado() == EstadoReserva.CONFIRMADA)
                        && reciente.llegadaRegistradaEn() == null
                        && !reciente.fecha().atTime(reciente.horaInicio()).isBefore(LocalDateTime.now(reloj));
                return new Turno(respuesta(reciente, "Tu reserva #" + reciente.id() + " está " + estado(reciente) + ".", cancelable), null);
            }
            if (id == null) {
                var ahora = LocalDateTime.now(reloj);
                var proximas = reservas.obtenerMisReservas().stream()
                        .filter(item -> item.estado() == EstadoReserva.PENDIENTE || item.estado() == EstadoReserva.CONFIRMADA)
                        .filter(item -> !item.fecha().atTime(item.horaInicio()).isBefore(ahora))
                        .sorted(Comparator.comparing(ReservaResponseDTO::fecha).thenComparing(ReservaResponseDTO::horaInicio))
                        .limit(5).toList();
                if (proximas.isEmpty()) return sinDatos("No tienes reservas próximas.");
                if (proximas.size() > 1) {
                    boolean paraCancelar = cancelar;
                    return new Turno(new ChatIAResponseDTO(Estado.CLARIFICATION_REQUIRED,
                            paraCancelar ? "¿Cuál de tus reservas quieres cancelar?" : "¿Cuál de tus reservas quieres revisar?",
                            null, null, null, null, null,
                            proximas.stream().map(item -> tarjeta(item, false, paraCancelar)).toList()), null);
                }
                id = proximas.getFirst().id();
            }
            var reserva = reservas.obtenerReservaPorId(id);
            if (!cancelar) return new Turno(respuesta(reserva, "Tu reserva #" + id + " está " + estado(reserva) + ".",
                    reserva.estado() == EstadoReserva.PENDIENTE || reserva.estado() == EstadoReserva.CONFIRMADA), null);

            try {
                reserva = reservas.prepararCancelacionReserva(id);
            } catch (BusinessRuleException error) {
                return new Turno(respuesta(reserva, error.getMessage(), false), null);
            }
            var resumen = "Cancelar reserva #" + id + " en " + reserva.restauranteNombre() + ", el "
                    + reserva.fecha() + " a las " + reserva.horaInicio() + " para " + reserva.numeroComensales() + " personas.";
            return new Turno(respuesta(reserva, resumen, false), id);
        } catch (ResourceNotFoundException | NumberFormatException error) {
            return sinDatos("No encontré esa reserva en tu historial.");
        } catch (BusinessRuleException error) {
            return sinDatos(error.getMessage());
        }
    }

    ChatIAResponseDTO cancelar(Long id) {
        var reserva = reservas.cancelarReserva(id, null);
        return respuesta(reserva, "Tu reserva #" + id + " quedó cancelada.", false);
    }

    private static Turno sinDatos(String mensaje) {
        return new Turno(new ChatIAResponseDTO(Estado.NO_DATA, mensaje), null);
    }

    private static ChatIAResponseDTO respuesta(ReservaResponseDTO reserva, String mensaje, boolean cancelable) {
        return new ChatIAResponseDTO(Estado.ANSWER, mensaje, null, null, null, null, null,
                List.of(tarjeta(reserva, true, cancelable)));
    }

    private static ReservaChat tarjeta(ReservaResponseDTO reserva, boolean seleccionada, boolean cancelable) {
        return new ReservaChat(reserva.id(), reserva.restauranteNombre(), reserva.fecha(), reserva.horaInicio(),
                reserva.numeroComensales(), estado(reserva), seleccionada, cancelable);
    }

    private static String estado(ReservaResponseDTO reserva) {
        return reserva.estado().name().toLowerCase(Locale.ROOT).replace('_', ' ');
    }
}
