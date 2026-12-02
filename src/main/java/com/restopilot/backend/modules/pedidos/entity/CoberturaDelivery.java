package com.restopilot.backend.modules.pedidos.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "coberturas_delivery", uniqueConstraints = @UniqueConstraint(columnNames = {"restaurante_id", "distrito"}))
@Getter
@NoArgsConstructor
public class CoberturaDelivery {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(nullable = false)
    private Long restauranteId;
    @Column(nullable = false, length = 100)
    private String distrito;
    @Column(nullable = false, precision = 10, scale = 2)
    private BigDecimal tarifa;

    public CoberturaDelivery(Long restauranteId, String distrito, BigDecimal tarifa) {
        this.restauranteId = restauranteId;
        this.distrito = distrito;
        this.tarifa = tarifa;
    }
}
