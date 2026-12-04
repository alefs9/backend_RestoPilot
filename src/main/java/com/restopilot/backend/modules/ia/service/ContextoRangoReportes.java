package com.restopilot.backend.modules.ia.service;

import com.restopilot.backend.modules.reportes.dto.TipoReporte;
import java.text.Normalizer;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Interpreta las referencias al período anterior y las fechas explícitas del chat
 * administrativo. El texto se normaliza sin tildes antes de comparar.
 */
final class ContextoRangoReportes {
    private static final Pattern REFERENCIA = Pattern.compile(
            "(?s).*\\b(mismo|misma|mismos|mismas|igual|iguales|ese|esa|esos|esas|dicho|dicha|dichos|dichas|"
                    + "anterior|anteriores|previo|previa|previos|previas)\\b"
                    + ".{0,50}\\b(rango|fecha|fechas|periodo|periodos)\\b.*"
                    + "|(?s).*\\b(rango|fecha|fechas|periodo|periodos)\\b"
                    + ".{0,50}\\b(mismo|misma|mismos|mismas|igual|iguales|ese|esa|esos|esas|dicho|dicha|dichos|dichas|"
                    + "anterior|anteriores|previo|previa|previos|previas)\\b.*");

    private static final Pattern EXPLICITO = Pattern.compile(
            "\\b\\d{4}-\\d{2}-\\d{2}\\b|\\b\\d{4}-\\d{2}\\b|"
                    + "\\b(enero|febrero|marzo|abril|mayo|junio|julio|agosto|septiembre|setiembre|octubre|noviembre|diciembre)\\b|"
                    + "\\b\\d{1,2}\\s*(?:/|-)\\s*\\d{1,2}(?:\\s*(?:/|-)\\s*\\d{2,4})?\\b");

    private static final DateTimeFormatter DIA_MES = DateTimeFormatter.ofPattern("d 'de' MMMM", new Locale("es", "PE"));
    private static final DateTimeFormatter DIA_MES_ANIO = DateTimeFormatter.ofPattern("d 'de' MMMM 'de' yyyy", new Locale("es", "PE"));

    private ContextoRangoReportes() {
    }

    static boolean referenciaAnterior(String mensaje) {
        return mensaje != null && REFERENCIA.matcher(normalizar(mensaje)).matches();
    }

    static boolean contieneRangoExplicito(String mensaje) {
        return mensaje != null && EXPLICITO.matcher(normalizar(mensaje)).find();
    }

    static TipoReporte detectarTipo(String mensaje) {
        String texto = normalizar(mensaje);
        if (texto == null) return null;
        if (texto.matches("(?s).*\\b(platos?|vendidos?|vendidas?|ranking)\\b.*")) return TipoReporte.PLATOS;
        if (texto.matches("(?s).*\\b(pagos?|cobros?|cobramos|facturacion|ingresos?)\\b.*")) return TipoReporte.PAGOS;
        if (texto.matches("(?s).*\\b(atencion|atenciones|volumen)\\b.*")) return TipoReporte.ATENCIONES;
        if (texto.matches("(?s).*\\b(horarios?|demanda|pico|actividad)\\b.*")) return TipoReporte.DEMANDA;
        return null;
    }

    static String describir(RangoReporte rango) {
        LocalDate inicio = rango.inicio();
        LocalDate fin = rango.fin();
        String natural;
        if (inicio.getYear() == fin.getYear() && inicio.getMonth() == fin.getMonth()) {
            natural = "del " + inicio.getDayOfMonth() + " al " + fin.format(DIA_MES_ANIO);
        } else if (inicio.getYear() == fin.getYear()) {
            natural = "del " + inicio.format(DIA_MES) + " al " + fin.format(DIA_MES_ANIO);
        } else {
            natural = "del " + inicio.format(DIA_MES_ANIO) + " al " + fin.format(DIA_MES_ANIO);
        }
        return natural + " (" + inicio + " a " + fin + ")";
    }

    private static String normalizar(String texto) {
        return texto == null ? null : Normalizer.normalize(texto, Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "").toLowerCase(Locale.ROOT).strip();
    }
}
