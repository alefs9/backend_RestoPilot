package com.restopilot.backend.modules.ia.service;

import com.restopilot.backend.modules.ia.dto.ChatIAResponseDTO;
import com.restopilot.backend.modules.ia.dto.ChatIAResponseDTO.ComparacionChat;
import com.restopilot.backend.modules.ia.dto.ChatIAResponseDTO.Estado;
import com.restopilot.backend.modules.ia.dto.ChatIAResponseDTO.PeriodoChat;
import com.restopilot.backend.modules.ia.dto.ChatIAResponseDTO.RegistroComparacion;
import com.restopilot.backend.modules.pedidos.entity.TipoEntrega;
import com.restopilot.backend.modules.reportes.repository.ReporteRepository;
import com.restopilot.backend.security.AccesoRestaurante;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeParseException;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.regex.Pattern;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
class CompararPeriodosChat {
    private static final String FECHA = "(\\d{4}-\\d{2}-\\d{2})";
    private static final Pattern RANGOS = Pattern.compile(FECHA + " al " + FECHA + " (?:con|contra|vs) " + FECHA + " al " + FECHA);
    private final ReporteRepository reportes;
    private final ConversacionesAgente chats;
    private final AccesoRestaurante acceso;
    private final Clock reloj;

    private record Rango(LocalDateTime inicio, LocalDateTime fin) {}

    @Transactional(readOnly = true)
    ChatIAResponseDTO consultar(String mensaje, Long restaurante, UUID chat) {
        var texto = mensaje.replaceFirst("^¿", "").replaceAll("[.?! ]+$", "");
        var rangos = RANGOS.matcher(texto);
        boolean nueva = texto.matches("^(?:compara|comparar|comparacion)(?: .*)?$")
                || texto.matches("^(?:hoy (?:con|contra|vs) ayer|esta semana (?:con|contra|vs) (?:la )?semana pasada)(?: .*)?$")
                || rangos.matches();
        rangos.reset();
        boolean filtro = texto.matches("^(?:y )?solo (delivery|almuerzo|salon|recoger|llevar)$|^sin filtros$");
        if (!nueva && !filtro) return null;
        acceso.exigirGestion(restaurante);
        var previa = filtro && chat != null ? chats.ultimaComparacion(chat) : null;
        if (filtro && previa == null) return pregunta("Primero dime qué períodos quieres comparar.");
        String canal = previa == null || texto.equals("sin filtros") ? null : previa.canal();
        for (var tipo : TipoEntrega.values()) {
            if (texto.matches(".*\\b" + tipo.name().toLowerCase(java.util.Locale.ROOT) + "\\b.*")) canal = tipo.name();
        }
        boolean almuerzo = texto.contains("almuerzo") || previa != null && previa.almuerzo() && !texto.equals("sin filtros");
        var ahora = LocalDateTime.now(reloj).withNano(0);
        Rango actual;
        Rango anterior;
        try {
            if (previa != null) {
                actual = new Rango(previa.actual().inicio(), previa.actual().fin());
                anterior = new Rango(previa.anterior().inicio(), previa.anterior().fin());
            } else if (rangos.find()) {
                actual = rango(rangos.group(1), rangos.group(2));
                anterior = rango(rangos.group(3), rangos.group(4));
            } else if ((texto.contains("hoy") && texto.contains("ayer")) || texto.contains("turno actual")) {
                actual = new Rango(ahora.toLocalDate().atStartOfDay(), ahora);
                anterior = new Rango(actual.inicio().minusDays(1), actual.fin().minusDays(1));
            } else if (texto.contains("esta semana") && texto.contains("semana pasada")) {
                var lunes = ahora.toLocalDate().with(java.time.DayOfWeek.MONDAY).atStartOfDay();
                actual = new Rango(lunes, ahora);
                anterior = new Rango(lunes.minusWeeks(1), ahora.minusWeeks(1));
            } else {
                return pregunta("¿Qué períodos quieres comparar? Puedes decir «hoy con ayer» o indicar dos rangos de fechas.");
            }
        } catch (DateTimeParseException error) {
            return pregunta("Usa fechas válidas en formato AAAA-MM-DD.");
        }
        if (!valido(actual) || !valido(anterior)) return pregunta("Indica dos rangos de hasta 90 días con fechas en orden.");
        var primero = calcular(restaurante, actual, canal, almuerzo);
        var segundo = calcular(restaurante, anterior, canal, almuerzo);
        var comparacion = new ComparacionChat(primero, segundo, canal, almuerzo);
        var advertencia = sinDatos(primero) || sinDatos(segundo) ? " Al menos un período no tiene registros para estos filtros." : "";
        var mensajeComparacion = "Ventas cobradas: S/ " + primero.ventas().toPlainString()
                + " en el primer período y S/ " + segundo.ventas().toPlainString() + " en el segundo." + advertencia;
        return new ChatIAResponseDTO(Estado.ANSWER, mensajeComparacion, null, null, null, null, null, null,
                null, null, null, null, comparacion);
    }

    private PeriodoChat calcular(Long restaurante, Rango rango, String canal, boolean almuerzo) {
        var ventas = BigDecimal.ZERO;
        long cobrados = 0;
        long pedidos = 0;
        var franjas = new TreeMap<String, Long>();
        var canales = new TreeMap<String, Long>();
        var registros = new java.util.ArrayList<RegistroComparacion>();
        for (var fila : reportes.pedidosParaComparar(restaurante, rango.inicio(), rango.fin())) {
            var fecha = (LocalDateTime) fila[0];
            var modalidad = fila[1] == null ? "Sin modalidad" : ((TipoEntrega) fila[1]).name();
            if (!coincide(fecha, modalidad, canal, almuerzo)) continue;
            pedidos++;
            if (registros.size() < 10) {
                registros.add(new RegistroComparacion((Long) fila[4], "Pedido", fecha, fila[5].toString()));
            }
            franjas.merge(String.format("%02d:00", fecha.getHour()), 1L, Long::sum);
            canales.merge(modalidad, 1L, Long::sum);
            if (fila[2] instanceof BigDecimal monto && fila[3] instanceof LocalDateTime cobradoEn
                    && cobradoEn.isBefore(rango.fin())) {
                ventas = ventas.add(monto);
                cobrados++;
            }
        }
        Long reservas = null;
        if (canal == null) {
            long reservadas = 0;
            for (var fila : reportes.reservasParaComparar(restaurante, rango.inicio().toLocalDate(), rango.fin().toLocalDate())) {
                var fecha = ((java.time.LocalDate) fila[0]).atTime((LocalTime) fila[1]);
                if (fecha.isBefore(rango.inicio()) || !fecha.isBefore(rango.fin()) || !coincide(fecha, null, null, almuerzo)) continue;
                reservadas++;
                if (reservadas <= 10) {
                    registros.add(new RegistroComparacion((Long) fila[2], "Reserva", fecha, fila[3].toString()));
                }
            }
            reservas = reservadas;
        }
        var platos = new TreeMap<String, Long>();
        for (var fila : reportes.platosParaComparar(restaurante, rango.inicio(), rango.fin())) {
            if (coincide((LocalDateTime) fila[0], fila[1] == null ? null : ((TipoEntrega) fila[1]).name(), canal, almuerzo)) {
                platos.merge((String) fila[2], ((Number) fila[3]).longValue(), Long::sum);
            }
        }
        var ticket = cobrados == 0 ? null : ventas.divide(BigDecimal.valueOf(cobrados), 2, RoundingMode.HALF_UP);
        return new PeriodoChat(rango.inicio(), rango.fin(), ventas, pedidos, reservas, ticket,
                franjas, canales, platos, registros);
    }

    private static boolean coincide(LocalDateTime fecha, String modalidad, String canal, boolean almuerzo) {
        return (canal == null || canal.equals(modalidad)) && (!almuerzo || fecha.getHour() >= 12 && fecha.getHour() < 16);
    }

    private static Rango rango(String inicio, String fin) {
        var desde = java.time.LocalDate.parse(inicio);
        var hasta = java.time.LocalDate.parse(fin);
        return new Rango(desde.atStartOfDay(), hasta.isBefore(desde) ? hasta.atStartOfDay() : hasta.plusDays(1).atStartOfDay());
    }

    private static boolean valido(Rango rango) {
        return !rango.fin().isBefore(rango.inicio()) && !rango.fin().isAfter(rango.inicio().plusDays(90));
    }

    private static boolean sinDatos(PeriodoChat periodo) {
        return periodo.pedidos() == 0 && (periodo.reservas() == null || periodo.reservas() == 0);
    }

    private static ChatIAResponseDTO pregunta(String mensaje) {
        return new ChatIAResponseDTO(Estado.CLARIFICATION_REQUIRED, mensaje);
    }
}
