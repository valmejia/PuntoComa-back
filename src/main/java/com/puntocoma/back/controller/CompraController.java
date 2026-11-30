package com.puntocoma.back.controller;

import com.puntocoma.back.dto.CheckoutRequest;
import com.puntocoma.back.dto.CompraResponse;
import com.puntocoma.back.dto.HistorialItem;
import com.puntocoma.back.dto.LibroDigitalResponse;
import com.puntocoma.back.security.UsuarioAutenticado;
import com.puntocoma.back.service.CompraService;
import com.puntocoma.back.service.HistorialService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
public class CompraController {

    private final CompraService compraService;
    private final HistorialService historialService;

    public CompraController(CompraService compraService, HistorialService historialService) {
        this.compraService = compraService;
        this.historialService = historialService;
    }

    /** HU-07: paga el carrito con el pago simulado. 402 si la tarjeta se rechaza. */
    @PostMapping("/api/compras/checkout")
    @ResponseStatus(HttpStatus.CREATED)
    public CompraResponse checkout(@Valid @RequestBody CheckoutRequest req, @AuthenticationPrincipal UsuarioAutenticado actual) {
        return compraService.checkout(req, actual.id());
    }

    @GetMapping("/api/compras/mias")
    public List<CompraResponse> mias(@AuthenticationPrincipal UsuarioAutenticado actual) {
        return compraService.misCompras(actual.id());
    }

    /** HU-08: libros digitales comprados ("Mis libros"). */
    @GetMapping("/api/compras/digitales")
    public List<LibroDigitalResponse> digitales(@AuthenticationPrincipal UsuarioAutenticado actual) {
        return compraService.librosDigitales(actual.id());
    }

    @GetMapping("/api/compras/{id}")
    public CompraResponse detalle(@PathVariable Long id, @AuthenticationPrincipal UsuarioAutenticado actual) {
        return compraService.detalle(id, actual);
    }

    /** HU-13: historial de compras y préstamos. {@code tipo} opcional: COMPRA o PRESTAMO. */
    @GetMapping("/api/historial")
    public List<HistorialItem> historial(@RequestParam(required = false) String tipo,
                                         @AuthenticationPrincipal UsuarioAutenticado actual) {
        return historialService.historial(actual.id(), tipo);
    }
}
