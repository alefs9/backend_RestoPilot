package com.restopilot.backend.modules.ia.service;

import com.restopilot.backend.modules.ia.dto.ChatIAResponseDTO;
import com.restopilot.backend.modules.ia.dto.ChatIAResponseDTO.Estado;
import com.restopilot.backend.modules.ia.dto.ChatIAResponseDTO.TurnoChat;
import com.restopilot.backend.security.AccesoRestaurante;
import java.time.Clock;
import java.time.LocalDateTime;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
class ResumenTurnoChat {
    private final OperarPedidosChat pedidos;
    private final OperarReservasChat reservas;
    private final OperarPagosChat pagos;
    private final AccesoRestaurante acceso;
    private final Clock reloj;

    ChatIAResponseDTO consultar(String mensaje, Long restaurante) {
        var texto = mensaje.replaceFirst("^¿", "").replaceAll("[.?! ]+$", "");
        if (!texto.matches("(que queda pendiente( antes de cerrar)?|que falta para cerrar( el turno)?|"
                + "(muestrame |dame )?(el )?resumen del turno|cierre del turno)")) return null;
        acceso.exigirGestion(restaurante);
        var ahora = LocalDateTime.now(reloj);
        var cola = pedidos.cola(restaurante, false).respuesta();
        var agenda = reservas.agenda(restaurante, true).respuesta();
        var cobros = pagos.turno(restaurante, ahora.toLocalDate().toString()).respuesta();
        boolean sinPedidos = cola.pedidos() == null || cola.pedidos().isEmpty();
        boolean sinReservas = agenda.reservas() == null || agenda.reservas().isEmpty();
        var saldo = cobros.pagos().pendiente();
        var textoResumen = (sinPedidos ? "No hay pedidos abiertos. " : "Hay pedidos abiertos. ")
                + (sinReservas ? "No hay reservas en la próxima hora. " : "Hay reservas en la próxima hora. ")
                + "Quedan S/ " + saldo.toPlainString() + " por cobrar en pedidos de hoy.";
        return new ChatIAResponseDTO(Estado.ANSWER, textoResumen, null, null, null, null,
                cola.pedidos(), agenda.reservas(), null, cobros.pagos(), new TurnoChat(ahora.toLocalDate(), ahora));
    }
}
