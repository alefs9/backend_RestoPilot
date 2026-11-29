package com.restopilot.backend.modules.reservas.service;

import com.restopilot.backend.core.exception.*;
import com.restopilot.backend.modules.reservas.dto.ReservaResponseDTO;
import com.restopilot.backend.modules.reservas.entity.*;
import com.restopilot.backend.modules.reservas.mapper.ReservaMapper;
import com.restopilot.backend.modules.reservas.repository.ReservaRepository;
import com.restopilot.backend.modules.notificaciones.service.NotificacionService;
import com.restopilot.backend.security.AccesoRestaurante;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.*;

@Service
@RequiredArgsConstructor
public class AtencionReservaService {
    private final ReservaRepository reservas;
    private final ReservaMapper mapper;
    private final AccesoRestaurante acceso;
    private final NotificacionService notificaciones;
    private final ExpiracionReservasService expiracion;
    private final Clock clock;

    private Reserva obtenerParaGestion(Long id) {
        expiracion.expirarVencidas();
        Reserva r = reservas.findByIdForUpdate(id)
                .orElseThrow(() -> new ResourceNotFoundException("Reserva no encontrada."));
        acceso.exigirGestion(r.getRestaurante().getId());
        return r;
    }

    @Transactional
    public ReservaResponseDTO registrarLlegada(Long id) {
        return registrarLlegada(id, false);
    }

    @Transactional
    public ReservaResponseDTO registrarLlegada(Long id, boolean reconocerRegistrada) {
        Reserva r = obtenerParaGestion(id);
        if (reconocerRegistrada && r.getLlegadaRegistradaEn() != null) {
            return mapper.toResponse(r).conMensaje("La llegada ya se registró a las "
                    + r.getLlegadaRegistradaEn().toLocalTime() + ".");
        }
        exigirConfirmada(r);
        if (r.getLlegadaRegistradaEn() != null)
            throw new BusinessRuleException("La llegada ya fue registrada.");
        // Se vuelve a evaluar tras adquirir el bloqueo por si transcurrió el límite.
        LocalDateTime ahora = LocalDateTime.now(clock);
        if (!ReglasCicloReserva.puedeRegistrarLlegada(r, ahora))
            throw new BusinessRuleException("La tolerancia de llegada ya venció.");
        r.setLlegadaRegistradaEn(ahora);
        reservas.saveAndFlush(r);
        notificaciones.enviar(r.getUsuario().getId(), "Reserva #" + id + ": llegada registrada.");
        return mapper.toResponse(r).conMensaje("Llegada registrada con éxito.");
    }

    @Transactional
    public ReservaResponseDTO completar(Long id) {
        return completar(id, false);
    }

    @Transactional
    public ReservaResponseDTO completar(Long id, boolean reconocerCompletada) {
        Reserva r = obtenerParaGestion(id);
        if (reconocerCompletada && r.getEstado() == EstadoReserva.COMPLETADA) {
            return mapper.toResponse(r).conMensaje("La reserva ya está completada.");
        }
        exigirConfirmada(r);
        if (r.getLlegadaRegistradaEn() == null)
            throw new BusinessRuleException("Debe registrar la llegada antes de completar la reserva.");
        LocalDateTime ahora = LocalDateTime.now(clock);
        if (!ReglasCicloReserva.puedeCompletar(r, ahora))
            throw new BusinessRuleException("No se puede completar antes de la hora de inicio.");
        r.setEstado(EstadoReserva.COMPLETADA);
        r.setCompletadaEn(ahora);
        reservas.saveAndFlush(r);
        notificaciones.enviar(r.getUsuario().getId(), "Reserva #" + id + ": COMPLETADA.");
        return mapper.toResponse(r).conMensaje("Reserva completada con éxito.");
    }
    private static void exigirConfirmada(Reserva reserva) {
        if (reserva.getEstado() != EstadoReserva.CONFIRMADA)
            throw new BusinessRuleException("La reserva debe estar CONFIRMADA.");
    }

}
