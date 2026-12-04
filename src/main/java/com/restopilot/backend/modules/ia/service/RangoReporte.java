package com.restopilot.backend.modules.ia.service;

import com.restopilot.backend.modules.reportes.dto.TipoReporte;
import java.time.LocalDate;

/** Rango inclusivo del último reporte válido de una conversación. */
public record RangoReporte(LocalDate inicio, LocalDate fin, TipoReporte tipo) {
    public RangoReporte(LocalDate inicio, LocalDate fin) {
        this(inicio, fin, null);
    }
}
