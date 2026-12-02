package com.restopilot.backend.modules.notificaciones.repository;

import com.restopilot.backend.modules.notificaciones.entity.CasoAvisoOperativo;
import java.time.LocalDate;
import java.util.Set;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface CasoAvisoOperativoRepository extends JpaRepository<CasoAvisoOperativo, Long> {
    @Query("select c.casoId from CasoAvisoOperativo c where c.reglaId = :regla and c.fechaTurno = :fecha")
    Set<Long> casosNotificados(Long regla, LocalDate fecha);
}
