package com.puntocoma.back.controller;

import com.puntocoma.back.dto.AgregarCarritoRequest;
import com.puntocoma.back.dto.CantidadRequest;
import com.puntocoma.back.dto.CarritoResponse;
import com.puntocoma.back.security.UsuarioAutenticado;
import com.puntocoma.back.service.CarritoService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

/** HU-06: carrito del usuario autenticado. Todas las respuestas devuelven el carrito actualizado. */
@RestController
@RequestMapping("/api/carrito")
public class CarritoController {

    private final CarritoService carritoService;

    public CarritoController(CarritoService carritoService) {
        this.carritoService = carritoService;
    }

    @GetMapping
    public CarritoResponse ver(@AuthenticationPrincipal UsuarioAutenticado actual) {
        return carritoService.ver(actual.id());
    }

    @PostMapping("/items")
    @ResponseStatus(HttpStatus.CREATED)
    public CarritoResponse agregar(@Valid @RequestBody AgregarCarritoRequest req, @AuthenticationPrincipal UsuarioAutenticado actual) {
        return carritoService.agregar(req, actual.id());
    }

    @PutMapping("/items/{id}")
    public CarritoResponse cantidad(@PathVariable Long id, @Valid @RequestBody CantidadRequest req,
                                    @AuthenticationPrincipal UsuarioAutenticado actual) {
        return carritoService.cambiarCantidad(id, req.cantidad(), actual.id());
    }

    @DeleteMapping("/items/{id}")
    public CarritoResponse quitar(@PathVariable Long id, @AuthenticationPrincipal UsuarioAutenticado actual) {
        return carritoService.quitar(id, actual.id());
    }

    @DeleteMapping
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void vaciar(@AuthenticationPrincipal UsuarioAutenticado actual) {
        carritoService.vaciar(actual.id());
    }
}
