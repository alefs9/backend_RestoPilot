package com.restopilot.backend.modules.ia.service;

import com.restopilot.backend.modules.ia.dto.ChatIAResponseDTO;
import com.restopilot.backend.modules.ia.dto.ChatIAResponseDTO.AvisoChat;
import com.restopilot.backend.modules.ia.dto.ChatIAResponseDTO.Estado;
import com.restopilot.backend.modules.notificaciones.entity.ReglaAvisoOperativo.Tipo;
import com.restopilot.backend.modules.notificaciones.service.AvisosOperativosService;
import java.util.List;
import java.util.regex.Pattern;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
class AvisosOperativosChat {
    private static final Pattern CAMBIO = Pattern.compile(
            "^(configura|ajusta|activa|desactiva) (?:los )?avisos? (?:de )?(pedidos demorados|reservas proximas)(?: (?:a |en )?([0-9]{1,3}) minutos)?$");
    private static final Pattern DEMORA = Pattern.compile(
            "^avisame si (?:un |el )?pedido (?:lleva|se demora|tarda) (?:mas de )?([0-9]{1,3}) minutos(?: (?:abierto|pendiente|en preparacion))?$");
    private static final Pattern RESERVA = Pattern.compile(
            "^avisame (?:cuando falten|con) ([0-9]{1,3}) minutos (?:para|antes de) (?:una |la )?reserva$");
    private final AvisosOperativosService avisos;

    record Paso(ChatIAResponseDTO respuesta, Tipo tipo, Integer minutos) {}

    Paso consultar(String texto, Long local) {
        texto = texto.replaceFirst("^¿", "").replaceAll("[.?! ]+$", "");
        if (texto.matches("^(?:(?:ver|lista|lista mis|muestra|dame) )?(?:mis |los )?avisos(?: operativos)?$")) {
            var reglas = avisos.consultar(local);
            long casos = reglas.stream().mapToLong(regla -> regla.casos().size()).sum();
            return new Paso(respuesta(reglas.isEmpty() ? "Todavía no tienes reglas de avisos para este restaurante."
                    : "Tus reglas tienen " + casos + " casos activos en este momento.", reglas), null, null);
        }
        var cambio = CAMBIO.matcher(texto);
        if (!cambio.matches()) {
            var demora = DEMORA.matcher(texto);
            if (demora.matches()) return proponer(Tipo.PEDIDO_DEMORADO, "pedidos demorados", Integer.valueOf(demora.group(1)), false);
            var reserva = RESERVA.matcher(texto);
            if (reserva.matches()) return proponer(Tipo.RESERVA_PROXIMA, "reservas próximas", Integer.valueOf(reserva.group(1)), false);
            return null;
        }
        var tipo = cambio.group(2).startsWith("pedidos") ? Tipo.PEDIDO_DEMORADO : Tipo.RESERVA_PROXIMA;
        boolean desactivar = cambio.group(1).equals("desactiva");
        Integer minutos = desactivar || cambio.group(3) == null ? null : Integer.valueOf(cambio.group(3));
        return proponer(tipo, cambio.group(2), minutos, desactivar);
    }

    private static Paso proponer(Tipo tipo, String etiqueta, Integer minutos, boolean desactivar) {
        if (!desactivar && (minutos == null || minutos < 1 || minutos > 240)) {
            return new Paso(new ChatIAResponseDTO(Estado.CLARIFICATION_REQUIRED, "Indica un umbral entre 1 y 240 minutos."),
                    null, null);
        }
        var resumen = desactivar ? "Desactivar avisos de " + etiqueta + "."
                : "Activar avisos de " + etiqueta + " con umbral de " + minutos + " minutos hasta el fin del turno.";
        return new Paso(new ChatIAResponseDTO(Estado.ANSWER, resumen), tipo, minutos);
    }

    ChatIAResponseDTO confirmar(Long local, String tipo, Integer minutos) {
        var regla = avisos.configurar(local, Tipo.valueOf(tipo), minutos);
        return respuesta(minutos == null ? "Desactivé el aviso." : "Guardé la regla. Los avisos aparecerán en la campana.",
                List.of(regla));
    }

    ChatIAResponseDTO conMarcas(Long local, ChatIAResponseDTO respuesta) {
        var reglas = tarjetas(avisos.consultar(local));
        if (reglas.isEmpty()) return respuesta;
        return new ChatIAResponseDTO(respuesta.estado(), respuesta.mensaje(), respuesta.datos(), respuesta.pedidoId(),
                respuesta.restaurantes(), respuesta.horarios(), respuesta.pedidos(), respuesta.reservas(), respuesta.platos(),
                respuesta.pagos(), respuesta.turno(), respuesta.carrito(), respuesta.comparacion(), respuesta.bloqueos(), reglas);
    }

    static ChatIAResponseDTO respuesta(String texto, List<AvisosOperativosService.Regla> reglas) {
        return new ChatIAResponseDTO(Estado.ANSWER, texto, null, null, null, null, null, null, null,
                null, null, null, null, null, tarjetas(reglas));
    }

    static List<AvisoChat> tarjetas(List<AvisosOperativosService.Regla> reglas) {
        return reglas.stream().map(regla -> new AvisoChat(regla.tipo().name(), regla.minutos(),
                regla.venceEn(), regla.activa(), regla.casos())).toList();
    }
}
