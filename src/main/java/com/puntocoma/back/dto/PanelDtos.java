package com.puntocoma.back.dto;

import com.puntocoma.back.entity.EstadoEntrega;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/** DTOs del panel de administración, ventas e inventario (HU-10, HU-11). */
public final class PanelDtos {
    private PanelDtos() {}

    public record PeriodoDto(LocalDate desde, LocalDate hasta, String etiqueta) {}

    /** {@code cambioPorcentaje}: variación contra el periodo anterior de igual duración (null si antes no hubo ventas). */
    public record Ventas(BigDecimal total, long compras, long articulos, BigDecimal fisico, BigDecimal digital,
                         Double cambioPorcentaje, long pendientesEntrega) {}

    public record Multas(BigDecimal cobradas, BigDecimal porCobrar) {}

    public record Prestamos(long activos, long vencidos, long retornosHoy, long nuevos) {}

    public record Catalogo(long titulos, long ejemplares, long bajoStock, long agotados, long digitales) {}

    public record Usuarios(long total, long nuevos) {}

    /** Punto de la gráfica diaria (últimos 7 días). */
    public record Dia(LocalDate fecha, String etiqueta, BigDecimal total) {}

    /** Punto de la gráfica semanal (últimas 4 semanas), físico vs digital. */
    public record Semana(String etiqueta, LocalDate desde, LocalDate hasta, BigDecimal fisico, BigDecimal digital) {}

    /** tipo: VENTA, PRESTAMO o DEVOLUCION. */
    public record Movimiento(String tipo, Long id, LocalDateTime fecha, String titulo, String detalle, BigDecimal monto) {}

    public record StockBajo(Long id, String titulo, String autor, String formato, int stock) {}

    public record Resumen(PeriodoDto periodo, Ventas ventas, Multas multas, Prestamos prestamos, Catalogo catalogo,
                          Usuarios usuarios, List<Dia> diario, List<Semana> semanal, List<Movimiento> movimientos,
                          List<StockBajo> stockBajo) {}

    public record EntregaRequest(@NotNull(message = "El estado es obligatorio") EstadoEntrega estado) {}

    public record StockRequest(@NotNull(message = "El stock es obligatorio")
                               @Min(value = 0, message = "El stock no puede ser negativo")
                               @Max(value = 9999, message = "El stock no puede exceder 9999") Integer stock) {}

    public record ReporteRequest(@NotNull(message = "El tipo de reporte es obligatorio") String tipo,
                                 String periodo, LocalDate desde, LocalDate hasta) {}
}
