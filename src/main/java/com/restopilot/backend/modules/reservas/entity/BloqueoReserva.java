package com.restopilot.backend.modules.reservas.entity;

import jakarta.persistence.*;
import java.time.LocalDate;
import java.time.LocalTime;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "bloqueos_reserva")
@Getter
@NoArgsConstructor
public class BloqueoReserva {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "restaurante_id", nullable = false)
    private Long restauranteId;
    @Column(name = "mesa_id")
    private Long mesaId;
    @Column(length = 80)
    private String zona;
    @Column(nullable = false)
    private LocalDate fecha;
    @Column(nullable = false)
    private LocalTime inicio;
    @Column(nullable = false)
    private LocalTime fin;

    public BloqueoReserva(Long restauranteId, Long mesaId, LocalDate fecha, LocalTime inicio, LocalTime fin) {
        this(restauranteId, mesaId, null, fecha, inicio, fin);
    }

    public BloqueoReserva(Long restauranteId, Long mesaId, String zona, LocalDate fecha, LocalTime inicio, LocalTime fin) {
        this.restauranteId = restauranteId;
        this.zona = zona;
        this.mesaId = mesaId;
        this.fecha = fecha;
        this.inicio = inicio;
        this.fin = fin;
    }

    public boolean afecta(Mesa mesa, LocalTime desde, LocalTime hasta) {
        return (mesaId == null || mesaId.equals(mesa.getId()))
                && (zona == null || zona.equals(mesa.getZona())) && solapa(desde, hasta);
    }

    public boolean solapa(LocalTime desde, LocalTime hasta) {
        return inicio.isBefore(hasta) && fin.isAfter(desde);
    }
}
