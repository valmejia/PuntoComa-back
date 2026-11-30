package com.puntocoma.back.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * HU-13: transacción del historial. {@code tipo}: COMPRA o PRESTAMO; {@code id} es el id de la compra o del préstamo.
 * {@code monto}: total pagado (compra) o multa (préstamo).
 */
public record HistorialItem(String tipo, Long id, LocalDateTime fecha, String titulo, String detalle, String estado,
                            BigDecimal monto) {}
