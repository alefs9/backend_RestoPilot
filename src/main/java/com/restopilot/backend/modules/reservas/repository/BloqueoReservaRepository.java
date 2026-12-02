package com.restopilot.backend.modules.reservas.repository;

import com.restopilot.backend.modules.reservas.entity.BloqueoReserva;
import java.time.LocalDate;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface BloqueoReservaRepository extends JpaRepository<BloqueoReserva, Long> {
    List<BloqueoReserva> findByRestauranteIdAndFechaOrderByInicioAsc(Long restauranteId, LocalDate fecha);
}
