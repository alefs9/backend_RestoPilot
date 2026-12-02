package com.restopilot.backend.modules.notificaciones.entity;

import jakarta.persistence.*;
import java.time.LocalDateTime;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "reglas_aviso_operativo", uniqueConstraints =
        @UniqueConstraint(columnNames = {"restaurante_id", "usuario_id", "tipo"}))
@Getter
@NoArgsConstructor
public class ReglaAvisoOperativo {
    public enum Tipo { PEDIDO_DEMORADO, RESERVA_PROXIMA }

    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(nullable = false)
    private Long restauranteId;
    @Column(nullable = false)
    private Long usuarioId;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private Tipo tipo;
    @Column(nullable = false)
    private int minutos;
    @Column(nullable = false)
    private LocalDateTime venceEn;
    @Column(nullable = false)
    private boolean activa;

    public ReglaAvisoOperativo(Long restauranteId, Long usuarioId, Tipo tipo) {
        this.restauranteId = restauranteId;
        this.usuarioId = usuarioId;
        this.tipo = tipo;
    }

    public void activar(int minutos, LocalDateTime venceEn) {
        this.minutos = minutos;
        this.venceEn = venceEn;
        activa = true;
    }

    public void desactivar() { activa = false; }
}
