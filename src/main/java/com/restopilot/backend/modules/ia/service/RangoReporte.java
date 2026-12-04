package com.restopilot.backend.modules.ia.service;

import java.time.LocalDate;

/** Rango inclusivo del último reporte válido de una conversación. */
public record RangoReporte(LocalDate inicio, LocalDate fin) {}
