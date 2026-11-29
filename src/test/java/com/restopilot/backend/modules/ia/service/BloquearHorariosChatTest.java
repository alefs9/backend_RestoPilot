package com.restopilot.backend.modules.ia.service;

import com.restopilot.backend.modules.reservas.entity.BloqueoReserva;
import com.restopilot.backend.modules.reservas.repository.BloqueoReservaRepository;
import com.restopilot.backend.modules.reservas.repository.MesaRepository;
import com.restopilot.backend.modules.reservas.repository.ReservaRepository;
import com.restopilot.backend.modules.restaurante.entity.Restaurante;
import com.restopilot.backend.modules.restaurante.repository.RestauranteRepository;
import com.restopilot.backend.security.AccesoRestaurante;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class BloquearHorariosChatTest {
    @Test
    void reabrirUnSubtramoDejaBloqueadosAmbosExtremos() {
        var bloqueos = mock(BloqueoReservaRepository.class);
        var restaurantes = mock(RestauranteRepository.class);
        var acceso = mock(AccesoRestaurante.class);
        var reloj = Clock.fixed(Instant.parse("2026-11-29T18:00:00Z"), ZoneId.of("America/Lima"));
        var servicio = new BloquearHorariosChat(bloqueos, mock(MesaRepository.class), mock(ReservaRepository.class),
                restaurantes, acceso, reloj);
        var fecha = LocalDate.of(2026, 11, 30);
        var existente = new BloqueoReserva(2L, null, fecha, LocalTime.of(14, 0), LocalTime.of(18, 0));
        when(bloqueos.findByRestauranteIdAndFechaOrderByInicioAsc(2L, fecha)).thenReturn(List.of(existente));
        when(restaurantes.findByIdForUpdate(2L)).thenReturn(Optional.of(new Restaurante()));

        var revision = servicio.consultar("reabre manana de 15:00 a 16:00", 2L);
        var tramos = revision.respuesta().bloqueos().bloqueados();
        assertEquals(2, tramos.size());
        assertEquals(LocalTime.of(15, 0), tramos.getFirst().fin());
        assertEquals(LocalTime.of(16, 0), tramos.getLast().inicio());
        verify(bloqueos, never()).save(any());

        servicio.confirmar(2L, revision.cambio(), revision.resumen());
        verify(bloqueos).deleteAll(List.of(existente));
        verify(bloqueos, times(2)).save(any());
        verify(acceso, times(2)).exigirGestion(2L);
    }
}
