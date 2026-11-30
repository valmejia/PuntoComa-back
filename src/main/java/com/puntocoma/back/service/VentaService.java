package com.puntocoma.back.service;

import com.puntocoma.back.dto.CompraResponse;
import com.puntocoma.back.entity.*;
import com.puntocoma.back.exception.ApiException;
import com.puntocoma.back.repository.CompraRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/** HU-10 / CU-10: el vendedor consulta las ventas y actualiza la entrega de los pedidos físicos. */
@Service
public class VentaService {

    private final CompraRepository compraRepository;

    public VentaService(CompraRepository compraRepository) {
        this.compraRepository = compraRepository;
    }

    /** Ventas del periodo; filtros opcionales por estado de entrega y formato. */
    @Transactional(readOnly = true)
    public List<CompraResponse> listar(Periodo p, EstadoEntrega estado, FormatoLibro formato) {
        return compras(p).stream()
                .filter(c -> estado == null || c.getEstadoEntrega() == estado)
                .filter(c -> formato == null || c.getItems().stream().anyMatch(i -> i.getFormato() == formato))
                .map(CompraResponse::de)
                .toList();
    }

    @Transactional(readOnly = true)
    public List<Compra> compras(Periodo p) {
        return compraRepository.findByFechaGreaterThanEqualAndFechaLessThanOrderByFechaDescIdDesc(p.inicio(), p.finExclusivo());
    }

    /**
     * Flujo de entrega: PENDIENTE → ENVIADA (envío) o LISTA_RETIRO (retiro) → ENTREGADA.
     * Las compras digitales se entregan solas.
     */
    @Transactional
    public CompraResponse cambiarEntrega(Long id, EstadoEntrega nuevo) {
        Compra c = compraRepository.findWithItemsById(id).orElseThrow(() -> ApiException.noEncontrado("Venta no encontrada"));
        if (c.getModalidadEntrega() == ModalidadEntrega.DIGITAL) {
            throw ApiException.badRequest("Las compras digitales se entregan automáticamente");
        }
        EstadoEntrega actual = c.getEstadoEntrega();
        EstadoEntrega intermedio = c.getModalidadEntrega() == ModalidadEntrega.ENVIO ? EstadoEntrega.ENVIADA : EstadoEntrega.LISTA_RETIRO;
        boolean valido = (actual == EstadoEntrega.PENDIENTE && (nuevo == intermedio || nuevo == EstadoEntrega.ENTREGADA))
                || (actual == intermedio && nuevo == EstadoEntrega.ENTREGADA);
        if (!valido) {
            throw ApiException.conflicto("No se puede pasar de " + actual + " a " + nuevo
                    + (c.getModalidadEntrega() == ModalidadEntrega.ENVIO ? " (pedido con envío postal)" : " (pedido para retiro en local)"));
        }
        c.setEstadoEntrega(nuevo);
        return CompraResponse.de(c);
    }
}
