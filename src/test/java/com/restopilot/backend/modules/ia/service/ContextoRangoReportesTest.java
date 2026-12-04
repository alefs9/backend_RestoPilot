package com.restopilot.backend.modules.ia.service;

import com.restopilot.backend.modules.reportes.dto.TipoReporte;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ContextoRangoReportesTest {

    @Test
    void reconoceReferenciasAlMismoRangoOFechas() {
        assertTrue(ContextoRangoReportes.referenciaAnterior("Ahora muéstrame los platos más vendidos para el mismo rango"));
        assertTrue(ContextoRangoReportes.referenciaAnterior("¿Y con las mismas fechas?"));
        assertTrue(ContextoRangoReportes.referenciaAnterior("Quiero los pagos de ese mismo período"));
        assertTrue(ContextoRangoReportes.referenciaAnterior("Repite el reporte del rango anterior"));
        assertTrue(ContextoRangoReportes.referenciaAnterior("Usa esas fechas, por favor"));
    }

    @Test
    void noConfundeOtrasReferenciasConUnRango() {
        assertFalse(ContextoRangoReportes.referenciaAnterior("Quiero el mismo plato"));
        assertFalse(ContextoRangoReportes.referenciaAnterior("Muéstrame otro rango"));
        assertFalse(ContextoRangoReportes.referenciaAnterior("¿Cuál fue el volumen de atención del 1 al 15 de noviembre de 2026?"));
    }

    @Test
    void detectaRangosExplicitos() {
        assertTrue(ContextoRangoReportes.contieneRangoExplicito("del 1 al 15 de noviembre de 2026"));
        assertTrue(ContextoRangoReportes.contieneRangoExplicito("2026-11-01 a 2026-11-15"));
        assertTrue(ContextoRangoReportes.contieneRangoExplicito("noviembre de 2026"));
        assertTrue(ContextoRangoReportes.contieneRangoExplicito("01/11/2026 al 15/11/2026"));
        assertFalse(ContextoRangoReportes.contieneRangoExplicito("para el mismo rango"));
    }

    @Test
    void detectaLaMetricaSolicitada() {
        assertEquals(TipoReporte.PLATOS,
                ContextoRangoReportes.detectarTipo("Ahora muéstrame los platos más vendidos para el mismo rango"));
        assertEquals(TipoReporte.PAGOS,
                ContextoRangoReportes.detectarTipo("¿Y cuánto cobramos en ese mismo período?"));
        assertEquals(TipoReporte.ATENCIONES,
                ContextoRangoReportes.detectarTipo("Dame el volumen de atención para las mismas fechas"));
        assertEquals(TipoReporte.DEMANDA,
                ContextoRangoReportes.detectarTipo("¿Y los horarios de mayor demanda del rango anterior?"));
        assertNull(ContextoRangoReportes.detectarTipo("¿Y ahora?"));
    }

    @Test
    void describeElRangoConFechasNaturalesEIsos() {
        assertEquals("del 1 al 15 de noviembre de 2026 (2026-11-01 a 2026-11-15)",
                ContextoRangoReportes.describir(new RangoReporte(
                        LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 15))));
        assertEquals("del 30 de noviembre al 2 de diciembre de 2026 (2026-11-30 a 2026-12-02)",
                ContextoRangoReportes.describir(new RangoReporte(
                        LocalDate.of(2026, 11, 30), LocalDate.of(2026, 12, 2))));
    }
    @Test
    void soloCorrigeMesesCuandoLaFraseEsUnPeriodoCompleto() {
        assertTrue(ContextoRangoReportes.soloPeriodo("¿Y de marzo a octube de 2026?"));
        assertEquals(java.time.LocalDate.of(2026, 10, 31),
                ContextoRangoReportes.leerPeriodo("¿Y de marzo a octube de 2026?").fin());
        assertFalse(ContextoRangoReportes.soloPeriodo("Pagos de marzo a octube de 2026"));
        assertFalse(ContextoRangoReportes.soloPeriodo("de judio de 2026"));
    }
}
