package com.puntocoma.back.dto;

import com.puntocoma.back.entity.ArchivoTipo;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

import java.time.LocalDateTime;
import java.util.List;

/** DTOs del visualizador (HU-09). */
public final class LectorDtos {
    private LectorDtos() {}

    /** {@code muestra}: el libro aún no tiene archivo y se lee la edición de muestra. */
    public record Info(Long libroId, String titulo, String autor, ArchivoTipo tipo, boolean muestra, int totalPaginas,
                       List<Capitulo> capitulos, int pagina, int porcentaje, LocalDateTime actualizado) {}

    public record Capitulo(String titulo, int pagina) {}

    /**
     * Una página. EPUB: {@code parrafos} y {@code encabezado} (título si la página abre capítulo).
     * PDF: {@code imagen} como data URI JPEG y su tamaño para mantener la proporción.
     */
    public record Pagina(int numero, int total, ArchivoTipo tipo, int capitulo, int totalCapitulos, String capituloTitulo,
                         String encabezado, List<String> parrafos, String imagen, Integer ancho, Integer alto) {}

    public record ProgresoRequest(@NotNull(message = "La página es obligatoria") @Min(value = 1, message = "Página inválida") Integer pagina) {}

    public record Progreso(Long libroId, int pagina, int totalPaginas, int porcentaje, LocalDateTime actualizado) {}
}
