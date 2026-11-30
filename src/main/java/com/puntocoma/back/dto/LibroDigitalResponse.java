package com.puntocoma.back.dto;

import com.puntocoma.back.entity.ArchivoTipo;

import java.time.LocalDateTime;

/** Libro digital comprado, listo para descargar. {@code archivoSubido=false}: se entrega una edición de muestra en PDF. */
public record LibroDigitalResponse(LibroResponse libro, Long compraId, String referencia, LocalDateTime fechaCompra,
                                   ArchivoTipo archivoTipo, boolean archivoSubido) {}
