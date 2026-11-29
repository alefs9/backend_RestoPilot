package com.restopilot.backend.modules.ia.service;

import com.restopilot.backend.core.exception.BusinessRuleException;
import com.restopilot.backend.modules.ia.dto.ChatIAResponseDTO;
import com.restopilot.backend.modules.ia.dto.ChatIAResponseDTO.Estado;
import com.restopilot.backend.modules.ia.dto.ChatIAResponseDTO.FranjaChat;
import com.restopilot.backend.modules.ia.dto.ChatIAResponseDTO.BloqueosChat;
import com.restopilot.backend.modules.reservas.entity.BloqueoReserva;
import com.restopilot.backend.modules.reservas.entity.EstadoReserva;
import com.restopilot.backend.modules.reservas.repository.BloqueoReservaRepository;
import com.restopilot.backend.modules.reservas.repository.MesaRepository;
import com.restopilot.backend.modules.reservas.repository.ReservaRepository;
import com.restopilot.backend.modules.restaurante.repository.RestauranteRepository;
import com.restopilot.backend.security.AccesoRestaurante;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.regex.Pattern;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
class BloquearHorariosChat {
    private static final String DIA = "(hoy|manana|[0-9]{4}-[0-9]{2}-[0-9]{2})";
    private static final String HORA = "([0-9]{1,2}:[0-9]{2})";
    private static final Pattern CAMBIO = Pattern.compile("^(bloquea|bloquear|reabre|reabrir) (?:horario )?"
            + DIA + " de " + HORA + " a " + HORA + "(?: (?:en )?(?:mesa ([0-9]{1,8})|zona (.{1,80})))?$");
    private static final Pattern LISTA = Pattern.compile("^(?:(?:lista|listar|ver|muestra) )?bloqueos(?: (?:de )?" + DIA + ")?$");

    private final BloqueoReservaRepository bloqueos;
    private final MesaRepository mesas;
    private final ReservaRepository reservas;
    private final RestauranteRepository restaurantes;
    private final AccesoRestaurante acceso;
    private final Clock reloj;

    record Cambio(LocalDate fecha, LocalTime inicio, LocalTime fin, Long mesaId, Integer mesa, boolean bloquear, String zona) {}
    record Paso(ChatIAResponseDTO respuesta, Cambio cambio, List<String> resumen) {}
    private record Efecto(List<BloqueoReserva> eliminar, List<FranjaChat> agregar, List<FranjaChat> resultado) {}

    @Transactional(readOnly = true)
    Paso consultar(String texto, Long local) {
        texto = texto.replaceFirst("^¿", "").replaceAll("[.?! ]+$", "");
        var lista = LISTA.matcher(texto);
        var cambio = CAMBIO.matcher(texto);
        try {
            if (lista.matches()) {
                acceso.exigirGestion(local);
                var fecha = fecha(lista.group(1));
                var franjas = listar(local, fecha).stream().map(franja -> tarjeta(franja, numeroMesa(franja.getMesaId()))).toList();
                return new Paso(respuesta(franjas.isEmpty() ? "No hay bloqueos para esa fecha." : "Estos son los bloqueos del día.",
                        new BloqueosChat(fecha, franjas, List.of(), List.of())), null, List.of());
            }
            if (!cambio.matches()) {
                return texto.matches("^(bloquea|bloquear|reabre|reabrir) (?:horario|reservas).*")
                        ? pregunta("Indica día y tramo. Por ejemplo, «bloquea mañana de 14:00 a 16:00 mesa 3».") : null;
            }
            acceso.exigirGestion(local);
            var fecha = fecha(cambio.group(2));
            var inicio = hora(cambio.group(3));
            var fin = hora(cambio.group(4));
            if (fecha.isBefore(LocalDate.now(reloj)) || !inicio.isBefore(fin)) return pregunta("Indica un día vigente y un tramo en orden.");
            Integer numero = cambio.group(5) == null ? null : Integer.valueOf(cambio.group(5));
            Long mesaId = null;
            if (numero != null) {
                var mesa = mesas.findByRestauranteIdAndNumero(local, numero).orElse(null);
                if (mesa == null) return pregunta("Esa mesa no existe en este restaurante.");
                mesaId = mesa.getId();
            }
            var zona = cambio.group(6) == null ? null : cambio.group(6).strip();
            if (zona != null && mesas.findByRestauranteId(local).stream().noneMatch(mesa -> zona.equals(mesa.getZona()))) {
                return pregunta("No encontré esa zona en este restaurante.");
            }
            return preparar(local, new Cambio(fecha, inicio, fin, mesaId, numero, cambio.group(1).startsWith("bloquea"), zona));
        } catch (DateTimeParseException error) {
            return pregunta("Usa una fecha válida y horas como 14:00 a 16:00.");
        }
    }

    private Paso preparar(Long local, Cambio cambio) {
        var existentes = listar(local, cambio.fecha());
        var efecto = calcular(cambio, existentes);
        if (efecto.eliminar().isEmpty() && efecto.agregar().isEmpty()) {
            return pregunta(cambio.bloquear() ? "Ese tramo ya está bloqueado." : "Ese tramo no tiene bloqueos para ese ámbito.");
        }
        var ocupadas = reservas.findByRestauranteIdAndFechaOrderByHoraInicioAsc(local, cambio.fecha()).stream()
                .filter(r -> r.getEstado() == EstadoReserva.CONFIRMADA || r.getEstado() == EstadoReserva.PENDIENTE)
                .filter(r -> cambio.mesaId() == null || cambio.mesaId().equals(r.getMesa().getId()))
                .filter(r -> cambio.zona() == null || cambio.zona().equals(r.getMesa().getZona()))
                .filter(r -> r.getHoraInicio().isBefore(cambio.fin()) && r.getHoraFin().isAfter(cambio.inicio()))
                .map(r -> "#" + r.getId() + " · mesa " + r.getMesa().getNumero() + " · " + r.getHoraInicio() + " a " + r.getHoraFin()).toList();
        var tramo = new FranjaChat(cambio.inicio(), cambio.fin(), cambio.mesa(), cambio.zona());
        var texto = (cambio.bloquear() ? "Bloquear " : "Reabrir ") + cambio.fecha() + " de " + cambio.inicio()
                + " a " + cambio.fin() + (cambio.zona() != null ? " en la zona " + cambio.zona() + "."
                : cambio.mesa() == null ? " en el restaurante." : " en la mesa " + cambio.mesa() + ".")
                + (ocupadas.isEmpty() ? "" : " Se conservan " + ocupadas.size() + " reservas existentes.");
        var resumen = new ArrayList<String>();
        existentes.forEach(franja -> resumen.add("bloqueo:" + franja.getId()));
        if (cambio.zona() != null) mesas.findByRestauranteId(local).stream()
                .filter(mesa -> cambio.zona().equals(mesa.getZona())).map(mesa -> mesa.getId())
                .sorted().forEach(id -> resumen.add("mesa:" + id));
        resumen.addAll(ocupadas);
        return new Paso(respuesta(texto, new BloqueosChat(cambio.fecha(), efecto.resultado(), cambio.bloquear() ? efecto.agregar() : List.of(tramo), ocupadas)),
                cambio, List.copyOf(resumen));
    }

    @Transactional
    ChatIAResponseDTO confirmar(Long local, Cambio cambio, List<String> resumen) {
        acceso.exigirGestion(local);
        restaurantes.findByIdForUpdate(local).orElseThrow(() -> new BusinessRuleException("El restaurante ya no está disponible."));
        if (cambio.fecha().isBefore(LocalDate.now(reloj)) || cambio.mesaId() != null
                && mesas.findByRestauranteIdAndNumero(local, cambio.mesa()).filter(m -> m.getId().equals(cambio.mesaId())).isEmpty()) {
            throw new BusinessRuleException("El día o la mesa del resumen ya no están disponibles.");
        }
        var vigente = preparar(local, cambio);
        if (vigente.cambio() == null || !resumen.equals(vigente.resumen())) {
            throw new BusinessRuleException("La agenda cambió. Revisa el tramo y vuelve a confirmar.");
        }
        var efecto = calcular(cambio, listar(local, cambio.fecha()));
        bloqueos.deleteAll(efecto.eliminar());
        for (var franja : efecto.agregar()) {
            bloqueos.save(new BloqueoReserva(local, cambio.mesaId(), cambio.zona(), cambio.fecha(), franja.inicio(), franja.fin()));
        }
        return respuesta(cambio.bloquear() ? "Bloqueo registrado. Las reservas existentes se conservan."
                        : "Tramo reabierto. Los demás bloqueos siguen vigentes.",
                new BloqueosChat(cambio.fecha(), efecto.resultado(), List.of(), vigente.respuesta().bloqueos().reservasExistentes()));
    }

    private Efecto calcular(Cambio cambio, List<BloqueoReserva> existentes) {
        var eliminar = new ArrayList<BloqueoReserva>();
        var agregar = new ArrayList<FranjaChat>();
        var restantes = new ArrayList<FranjaChat>();
        var cursor = cambio.inicio();
        for (var franja : existentes) {
            boolean afecta = franja.solapa(cambio.inicio(), cambio.fin());
            boolean mismoAmbito = Objects.equals(franja.getMesaId(), cambio.mesaId()) && Objects.equals(franja.getZona(), cambio.zona());
            if (!cambio.bloquear() && afecta && mismoAmbito) {
                eliminar.add(franja);
                if (franja.getInicio().isBefore(cambio.inicio())) agregar.add(new FranjaChat(franja.getInicio(), cambio.inicio(), cambio.mesa(), cambio.zona()));
                if (franja.getFin().isAfter(cambio.fin())) agregar.add(new FranjaChat(cambio.fin(), franja.getFin(), cambio.mesa(), cambio.zona()));
            } else {
                restantes.add(tarjeta(franja, numeroMesa(franja.getMesaId())));
            }
            if (cambio.bloquear() && afecta && mismoAmbito) {
                if (cursor.isBefore(franja.getInicio())) agregar.add(new FranjaChat(cursor, franja.getInicio(), cambio.mesa(), cambio.zona()));
                if (cursor.isBefore(franja.getFin())) cursor = franja.getFin();
            }
        }
        if (cambio.bloquear() && cursor.isBefore(cambio.fin())) agregar.add(new FranjaChat(cursor, cambio.fin(), cambio.mesa(), cambio.zona()));
        restantes.addAll(agregar);
        restantes.sort(java.util.Comparator.comparing(FranjaChat::inicio));
        return new Efecto(eliminar, agregar, restantes);
    }

    private List<BloqueoReserva> listar(Long local, LocalDate fecha) {
        return bloqueos.findByRestauranteIdAndFechaOrderByInicioAsc(local, fecha);
    }

    private Integer numeroMesa(Long id) {
        return id == null ? null : mesas.findById(id).map(mesa -> mesa.getNumero()).orElse(null);
    }

    private LocalDate fecha(String texto) {
        if (texto == null || texto.equals("hoy")) return LocalDate.now(reloj);
        return texto.equals("manana") ? LocalDate.now(reloj).plusDays(1) : LocalDate.parse(texto);
    }

    private static LocalTime hora(String texto) {
        return LocalTime.parse(texto.length() == 4 ? "0" + texto : texto);
    }

    private static FranjaChat tarjeta(BloqueoReserva bloqueo, Integer mesa) {
        return new FranjaChat(bloqueo.getInicio(), bloqueo.getFin(), mesa, bloqueo.getZona());
    }

    private static Paso pregunta(String mensaje) {
        return new Paso(new ChatIAResponseDTO(Estado.CLARIFICATION_REQUIRED, mensaje), null, List.of());
    }

    private static ChatIAResponseDTO respuesta(String mensaje, BloqueosChat tarjeta) {
        return new ChatIAResponseDTO(Estado.ANSWER, mensaje, null, null, null, null, null, null, null,
                null, null, null, null, tarjeta);
    }
}
