package com.restopilot.backend.modules.notificaciones.entity;

import jakarta.persistence.*;
import java.time.LocalDate;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "casos_aviso_operativo", uniqueConstraints =
        @UniqueConstraint(columnNames = {"regla_id", "fecha_turno", "caso_id"}))
@NoArgsConstructor
public class CasoAvisoOperativo {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(nullable = false)
    private Long reglaId;
    @Column(nullable = false)
    private LocalDate fechaTurno;
    @Column(nullable = false)
    private Long casoId;

    public CasoAvisoOperativo(Long reglaId, LocalDate fechaTurno, Long casoId) {
        this.reglaId = reglaId;
        this.fechaTurno = fechaTurno;
        this.casoId = casoId;
    }
}
