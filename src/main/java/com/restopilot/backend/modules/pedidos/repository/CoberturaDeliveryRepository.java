package com.restopilot.backend.modules.pedidos.repository;

import com.restopilot.backend.modules.pedidos.entity.CoberturaDelivery;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface CoberturaDeliveryRepository extends JpaRepository<CoberturaDelivery, Long> {
    List<CoberturaDelivery> findByRestauranteIdOrderByDistrito(Long restauranteId);
    Optional<CoberturaDelivery> findByRestauranteIdAndDistrito(Long restauranteId, String distrito);

    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_READ)
    @org.springframework.data.jpa.repository.Query("""
            select c from CoberturaDelivery c where c.restauranteId = :restauranteId and c.distrito = :distrito
            """)
    Optional<CoberturaDelivery> buscarTarifaVigente(Long restauranteId, String distrito);
}
