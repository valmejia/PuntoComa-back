package com.puntocoma.back.service;

import com.puntocoma.back.dto.CompraResponse;
import com.puntocoma.back.dto.HistorialItem;
import com.puntocoma.back.dto.PrestamoResponse;
import com.puntocoma.back.exception.ApiException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/** HU-13 / CU-13: historial de compras y préstamos del usuario. */
@Service
public class HistorialService {

    private final CompraService compraService;
    private final PrestamoService prestamoService;

    public HistorialService(CompraService compraService, PrestamoService prestamoService) {
        this.compraService = compraService;
        this.prestamoService = prestamoService;
    }

    /** {@code tipo}: null (todo), COMPRA o PRESTAMO. */
    @Transactional(readOnly = true)
    public List<HistorialItem> historial(Long usuarioId, String tipo) {
        String t = tipo == null ? null : tipo.trim().toUpperCase(Locale.ROOT);
        if (t != null && !t.equals("COMPRA") && !t.equals("PRESTAMO")) {
            throw ApiException.badRequest("tipo debe ser COMPRA o PRESTAMO");
        }
        List<HistorialItem> items = new ArrayList<>();
        if (t == null || t.equals("COMPRA")) {
            for (CompraResponse c : compraService.misCompras(usuarioId)) {
                String titulo = c.items().size() == 1
                        ? c.items().get(0).titulo()
                        : c.items().get(0).titulo() + " y " + (c.items().size() - 1) + " más";
                items.add(new HistorialItem("COMPRA", c.id(), c.fecha(), titulo,
                        c.referencia() + " · " + c.articulos() + " artículo" + (c.articulos() == 1 ? "" : "s") + " · " + c.metodoPago(),
                        c.estado().name(), c.total()));
            }
        }
        if (t == null || t.equals("PRESTAMO")) {
            for (PrestamoResponse p : prestamoService.misPrestamos(usuarioId)) {
                items.add(new HistorialItem("PRESTAMO", p.id(), p.fechaPrestamo().atStartOfDay(), p.libro().titulo(),
                        "Préstamo de " + p.libro().autor(), p.estado(), p.multa()));
            }
        }
        items.sort(Comparator.comparing(HistorialItem::fecha).reversed().thenComparing(HistorialItem::id, Comparator.reverseOrder()));
        return items;
    }
}
