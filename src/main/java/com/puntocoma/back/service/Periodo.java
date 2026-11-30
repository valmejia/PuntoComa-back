package com.puntocoma.back.service;

import com.puntocoma.back.exception.ApiException;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.time.temporal.IsoFields;
import java.util.Locale;

/** Rango de fechas inclusivo para el panel, ventas y reportes. */
public record Periodo(LocalDate desde, LocalDate hasta, String etiqueta) {

    private static final DateTimeFormatter MES = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.forLanguageTag("es-MX"));
    private static final DateTimeFormatter DIA = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.forLanguageTag("es-MX"));

    public LocalDateTime inicio() { return desde.atStartOfDay(); }
    public LocalDateTime finExclusivo() { return hasta.plusDays(1).atStartOfDay(); }
    public boolean contiene(LocalDate d) { return d != null && !d.isBefore(desde) && !d.isAfter(hasta); }
    public boolean contiene(LocalDateTime d) { return d != null && contiene(d.toLocalDate()); }

    /** Periodo anterior de la misma duración (para comparar). */
    public Periodo anterior() {
        long dias = ChronoUnit.DAYS.between(desde, hasta) + 1;
        return new Periodo(desde.minusDays(dias), desde.minusDays(1), "periodo anterior");
    }

    /**
     * {@code tipo}: MES (por defecto), TRIMESTRE o ANIO, relativos a {@code hoy};
     * si se envían {@code desde}/{@code hasta} (yyyy-MM-dd) se usa ese rango.
     */
    public static Periodo de(String tipo, LocalDate desde, LocalDate hasta, LocalDate hoy) {
        if (desde != null || hasta != null) {
            if (desde == null || hasta == null) throw ApiException.badRequest("Envía ambas fechas: desde y hasta");
            if (hasta.isBefore(desde)) throw ApiException.badRequest("La fecha final no puede ser anterior a la inicial");
            if (ChronoUnit.DAYS.between(desde, hasta) > 3660) throw ApiException.badRequest("El rango máximo es de 10 años");
            return new Periodo(desde, hasta, DIA.format(desde) + " – " + DIA.format(hasta));
        }
        String t = tipo == null ? "MES" : tipo.trim().toUpperCase(Locale.ROOT);
        return switch (t) {
            case "MES" -> new Periodo(hoy.withDayOfMonth(1), hoy.withDayOfMonth(hoy.lengthOfMonth()), capital(MES.format(hoy)));
            case "TRIMESTRE" -> {
                LocalDate ini = hoy.with(IsoFields.DAY_OF_QUARTER, 1);
                yield new Periodo(ini, ini.plusMonths(3).minusDays(1), "T" + hoy.get(IsoFields.QUARTER_OF_YEAR) + " " + hoy.getYear());
            }
            case "ANIO" -> new Periodo(hoy.withDayOfYear(1), hoy.withDayOfYear(hoy.lengthOfYear()), "Año " + hoy.getYear());
            default -> throw ApiException.badRequest("periodo debe ser MES, TRIMESTRE o ANIO");
        };
    }

    private static String capital(String s) {
        return s.isEmpty() ? s : Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }
}
