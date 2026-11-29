package com.restopilot.backend.modules.restaurante.repository;

import com.restopilot.backend.modules.restaurante.entity.Restaurante;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface RestauranteRepository extends JpaRepository<Restaurante, Long> {
    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @org.springframework.data.jpa.repository.Query("select r from Restaurante r where r.id = :id")
    java.util.Optional<Restaurante> findByIdForUpdate(Long id);
}