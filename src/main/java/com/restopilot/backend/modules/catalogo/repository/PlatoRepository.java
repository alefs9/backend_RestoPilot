package com.restopilot.backend.modules.catalogo.repository;

import com.restopilot.backend.modules.catalogo.entity.Plato;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface PlatoRepository extends JpaRepository<Plato, Long> {
    @EntityGraph(attributePaths = "categoria")
    List<Plato> findByRestauranteId(Long restauranteId);
    @EntityGraph(attributePaths = "categoria")
    List<Plato> findByRestauranteIdAndCategoriaId(Long restauranteId, Long categoriaId);
    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @org.springframework.data.jpa.repository.Query("select p from Plato p where p.id = :id")
    java.util.Optional<Plato> findByIdForUpdate(@org.springframework.data.repository.query.Param("id") Long id);

    boolean existsByCategoriaId(Long categoriaId);
    List<Plato> findByCategoriaId(Long categoriaId);
}
