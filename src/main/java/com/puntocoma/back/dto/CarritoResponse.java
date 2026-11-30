package com.puntocoma.back.dto;

import java.math.BigDecimal;
import java.util.List;

/**
 * Carrito con totales calculados por el servidor.
 * {@code requiereEntrega}: hay libros físicos, así que el checkout pide modalidad de entrega.
 * {@code listoParaPagar}: todos los artículos siguen disponibles.
 */
public record CarritoResponse(List<Item> items, int articulos, BigDecimal subtotal, BigDecimal envio, BigDecimal total,
                              boolean requiereEntrega, boolean listoParaPagar) {

    /** {@code disponible=false} con {@code aviso} cuando el libro ya no se puede comprar en esa cantidad. */
    public record Item(Long id, LibroResponse libro, int cantidad, BigDecimal subtotal, boolean disponible, String aviso) {}
}
