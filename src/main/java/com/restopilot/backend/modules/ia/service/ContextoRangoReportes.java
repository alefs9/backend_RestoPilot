package com.restopilot.backend.modules.ia.service;

import com.restopilot.backend.modules.reportes.dto.TipoReporte;
import java.text.Normalizer;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.List;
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

    private static final List<String> MESES = List.of("enero", "febrero", "marzo", "abril", "mayo", "junio",
            "julio", "agosto", "septiembre", "octubre", "noviembre", "diciembre");
    private static final String MES = "([a-z]{3,11})";
    private static final String PREFIJO = "^¿?\\s*(?:(?:y|ahora)\\s+)?";
    private static final String SUFIJO = "[.!?]*$";

    private static final Pattern MESES_COMPLETOS = Pattern.compile(PREFIJO
            + "(?:(?:de|desde|en) )?" + MES + "(?: (?:de )?(\\d{4}))?"
            + "(?: (?:a|hasta) " + MES + ")?(?: (?:de )?(\\d{4}))?" + SUFIJO);
    private static final Pattern DIAS_DEL_MES = Pattern.compile(PREFIJO
            + "del (\\d{1,2})(?: de " + MES + "(?: de (\\d{4}))?)?"
            + " al (\\d{1,2}) de " + MES + " de (\\d{4})" + SUFIJO);
    private static final Pattern FECHAS_ISO = Pattern.compile(PREFIJO
            + "(?:del? |desde )?(\\d{4}-\\d{2}-\\d{2}) (?:al?|hasta) (\\d{4}-\\d{2}-\\d{2})" + SUFIJO);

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

    static boolean soloPeriodo(String mensaje) {
        String texto = periodoNormalizado(mensaje);
        var meses = MESES_COMPLETOS.matcher(texto);
        if (meses.matches() && numeroMes(meses.group(1)) > 0
                && (meses.group(3) == null || numeroMes(meses.group(3)) > 0)) return true;
        var dias = DIAS_DEL_MES.matcher(texto);
        if (dias.matches() && numeroMes(dias.group(5)) > 0
                && (dias.group(2) == null || numeroMes(dias.group(2)) > 0)) return true;
        return FECHAS_ISO.matcher(texto).matches();
    }

    static RangoReporte leerPeriodo(String mensaje) {
        String texto = periodoNormalizado(mensaje);
        var meses = MESES_COMPLETOS.matcher(texto);
        var dias = DIAS_DEL_MES.matcher(texto);
        var iso = FECHAS_ISO.matcher(texto);
        try {
            if (meses.matches()) {
                String anioInicio = meses.group(2) == null ? meses.group(4) : meses.group(2);
                String anioFin = meses.group(4) == null ? anioInicio : meses.group(4);
                if (anioInicio == null) return null;
                String mesFin = meses.group(3) == null ? meses.group(1) : meses.group(3);
                var inicio = YearMonth.of(Integer.parseInt(anioInicio), numeroMes(meses.group(1)));
                var fin = YearMonth.of(Integer.parseInt(anioFin), numeroMes(mesFin));
                return new RangoReporte(inicio.atDay(1), fin.atEndOfMonth());
            }
            if (dias.matches()) {
                int anioFin = Integer.parseInt(dias.group(6));
                int anioInicio = dias.group(3) == null ? anioFin : Integer.parseInt(dias.group(3));
                String mesInicio = dias.group(2) == null ? dias.group(5) : dias.group(2);
                var inicio = YearMonth.of(anioInicio, numeroMes(mesInicio));
                var fin = YearMonth.of(anioFin, numeroMes(dias.group(5)));
                return new RangoReporte(inicio.atDay(Integer.parseInt(dias.group(1))),
                        fin.atDay(Integer.parseInt(dias.group(4))));
            }
            if (iso.matches()) {
                return new RangoReporte(LocalDate.parse(iso.group(1)), LocalDate.parse(iso.group(2)));
            }
        } catch (DateTimeException error) {
            return null;
        }
        return null;
    }

    private static int numeroMes(String texto) {
        int exacto = MESES.indexOf(texto);
        if (exacto >= 0) return exacto + 1;
        int candidato = 0;
        for (int i = 0; i < MESES.size(); i++) {
            if (!aUnaEdicion(texto, MESES.get(i))) continue;
            if (candidato != 0) return 0;
            candidato = i + 1;
        }
        return candidato;
    }

    private static boolean aUnaEdicion(String texto, String mes) {
        if (texto.length() > mes.length()) return aUnaEdicion(mes, texto);
        if (mes.length() - texto.length() > 1) return false;
        int i = 0;
        while (i < texto.length() && texto.charAt(i) == mes.charAt(i)) i++;
        if (mes.length() != texto.length()) return texto.regionMatches(i, mes, i + 1, texto.length() - i);
        if (i == texto.length()) return false;
        if (texto.regionMatches(i + 1, mes, i + 1, texto.length() - i - 1)) return true;
        return i + 1 < texto.length() && texto.charAt(i) == mes.charAt(i + 1)
                && texto.charAt(i + 1) == mes.charAt(i)
                && texto.regionMatches(i + 2, mes, i + 2, texto.length() - i - 2);
    }

    private static String periodoNormalizado(String mensaje) {
        return mensaje == null ? "" : normalizar(mensaje).replace("setiembre", "septiembre").replaceAll("\\s+", " ");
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
