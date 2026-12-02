package com.restopilot.backend.modules.notificaciones.repository;

import com.restopilot.backend.modules.notificaciones.entity.ReglaAvisoOperativo;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ReglaAvisoOperativoRepository extends JpaRepository<ReglaAvisoOperativo, Long> {
    interface Destinatario {
        Long getRestauranteId();
        Long getUsuarioId();
    }

    @org.springframework.data.jpa.repository.Query("""
            select distinct r.restauranteId as restauranteId, r.usuarioId as usuarioId
            from ReglaAvisoOperativo r where r.activa = true and r.venceEn > :ahora
            """)
    List<Destinatario> destinatariosActivos(java.time.LocalDateTime ahora);

    List<ReglaAvisoOperativo> findByRestauranteIdAndUsuarioIdOrderByTipo(Long restauranteId, Long usuarioId);
}
