package com.puntocoma.back.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

/** {@code cantidad} es opcional (1 por defecto). Los libros digitales siempre son 1. */
public record AgregarCarritoRequest(
        @NotNull(message = "El libro es obligatorio") Long libroId,
        @Min(value = 1, message = "La cantidad mínima es 1")
        @Max(value = 10, message = "La cantidad máxima es 10")
        Integer cantidad
) {}
