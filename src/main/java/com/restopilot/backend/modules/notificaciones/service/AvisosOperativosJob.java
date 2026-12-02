package com.restopilot.backend.modules.notificaciones.service;

import com.restopilot.backend.modules.notificaciones.repository.ReglaAvisoOperativoRepository;
import java.time.Clock;
import java.time.LocalDateTime;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@EnableScheduling
@RequiredArgsConstructor
@Slf4j
class AvisosOperativosJob {
    private final ReglaAvisoOperativoRepository reglas;
    private final AvisosOperativosService avisos;
    private final Clock reloj;

    @Scheduled(fixedDelay = 15000, initialDelay = 15000)
    void actualizar() {
        for (var destinatario : reglas.destinatariosActivos(LocalDateTime.now(reloj))) {
            try {
                avisos.actualizarCampana(destinatario.getRestauranteId(), destinatario.getUsuarioId());
            } catch (RuntimeException error) {
                log.warn("No se pudo actualizar un destinatario de avisos operativos", error);
            }
        }
    }
}
