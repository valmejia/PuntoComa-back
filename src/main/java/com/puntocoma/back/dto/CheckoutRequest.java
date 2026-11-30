package com.puntocoma.back.dto;

import com.puntocoma.back.entity.ModalidadEntrega;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * HU-07: pago simulado. {@code modalidadEntrega} (ENVIO o RETIRO) sólo es obligatoria si hay libros físicos.
 * Los datos de la tarjeta se validan y se descartan; sólo se guarda la marca y los últimos 4 dígitos.
 */
public record CheckoutRequest(
        ModalidadEntrega modalidadEntrega,
        @NotNull(message = "Los datos de pago son obligatorios") @Valid Tarjeta pago
) {
    public record Tarjeta(
            @NotBlank(message = "El nombre del titular es obligatorio")
            @Size(max = 100, message = "El nombre del titular es demasiado largo")
            String titular,

            @NotBlank(message = "El número de tarjeta es obligatorio")
            String numero,

            @NotBlank(message = "La fecha de vencimiento es obligatoria")
            @Pattern(regexp = "^(0[1-9]|1[0-2])/\\d{2}$", message = "Usa el formato MM/AA")
            String vencimiento,

            @NotBlank(message = "El CVV es obligatorio")
            @Pattern(regexp = "^\\d{3,4}$", message = "El CVV debe tener 3 o 4 dígitos")
            String cvv
    ) {}
}
