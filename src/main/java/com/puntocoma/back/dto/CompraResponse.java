package com.puntocoma.back.dto;

import com.puntocoma.back.entity.*;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

public record CompraResponse(Long id, String referencia, LocalDateTime fecha, EstadoCompra estado,
                             ModalidadEntrega modalidadEntrega, EstadoEntrega estadoEntrega, String metodoPago,
                             BigDecimal subtotal, BigDecimal envio, BigDecimal total, int articulos, List<Item> items,
                             Comprador comprador) {

    /** Datos del comprador (lo usa el panel de ventas del vendedor). */
    public record Comprador(Long id, String nombre, String email) {}

    /** {@code descargable}: libro digital que el comprador ya puede descargar (HU-08). */
    public record Item(Long libroId, String titulo, String autor, FormatoLibro formato, String portadaUrl,
                       BigDecimal precioUnitario, int cantidad, BigDecimal subtotal, boolean descargable,
                       ArchivoTipo archivoTipo) {}

    public static CompraResponse de(Compra c) {
        List<Item> items = c.getItems().stream().map(i -> {
            Libro l = i.getLibro();
            boolean digital = i.getFormato() == FormatoLibro.DIGITAL;
            return new Item(l.getId(), i.getTitulo(), i.getAutor(), i.getFormato(), l.getPortadaUrl(),
                    i.getPrecioUnitario(), i.getCantidad(), i.getSubtotal(), digital,
                    digital ? (l.getArchivoTipo() != null ? l.getArchivoTipo() : ArchivoTipo.PDF) : null);
        }).toList();
        int articulos = c.getItems().stream().mapToInt(CompraItem::getCantidad).sum();
        Usuario u = c.getUsuario();
        return new CompraResponse(c.getId(), c.getReferencia(), c.getFecha(), c.getEstado(), c.getModalidadEntrega(),
                c.getEstadoEntrega(), c.getMetodoPago(), c.getSubtotal(), c.getEnvio(), c.getTotal(), articulos, items,
                new Comprador(u.getId(), u.getNombre(), u.getEmail()));
    }
}
