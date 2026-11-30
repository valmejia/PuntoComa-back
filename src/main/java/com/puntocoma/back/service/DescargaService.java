package com.puntocoma.back.service;

import com.puntocoma.back.dto.EnlaceDescargaResponse;
import com.puntocoma.back.entity.FormatoLibro;
import com.puntocoma.back.entity.Libro;
import com.puntocoma.back.exception.ApiException;
import com.puntocoma.back.repository.LibroRepository;
import com.puntocoma.back.security.JwtService;
import com.puntocoma.back.security.UsuarioAutenticado;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Objects;

/** HU-08 / CU-08: sólo quien compró el libro digital (o su dueño / staff) puede descargarlo. */
@Service
public class DescargaService {

    private final LibroRepository libroRepository;
    private final CompraService compraService;
    private final ArchivoService archivoService;
    private final JwtService jwtService;
    private final long segundos;

    public DescargaService(LibroRepository libroRepository, CompraService compraService, ArchivoService archivoService,
                           JwtService jwtService, @Value("${app.descargas.expiracion-segundos}") long segundos) {
        this.libroRepository = libroRepository;
        this.compraService = compraService;
        this.archivoService = archivoService;
        this.jwtService = jwtService;
        this.segundos = segundos;
    }

    /** Genera un enlace temporal. {@code baseUrl} es la dirección con la que la app llegó al servidor. */
    @Transactional(readOnly = true)
    public EnlaceDescargaResponse enlace(Long libroId, UsuarioAutenticado actual, String baseUrl) {
        Libro libro = libroRepository.findById(libroId).orElseThrow(() -> ApiException.noEncontrado("Libro no encontrado"));
        if (libro.getFormato() != FormatoLibro.DIGITAL) {
            throw ApiException.badRequest("Sólo los libros digitales se pueden descargar");
        }
        boolean esDueno = Objects.equals(libro.getPublicadoPor().getId(), actual.id());
        if (!esDueno && !actual.esStaff() && !compraService.haComprado(actual.id(), libroId)) {
            throw ApiException.prohibido("Sólo puedes descargar libros digitales que hayas comprado");
        }
        String token = jwtService.generarTokenDescarga(actual.id(), libroId, segundos);
        var tipo = libro.getArchivoRuta() != null ? libro.getArchivoTipo() : com.puntocoma.back.entity.ArchivoTipo.PDF;
        return new EnlaceDescargaResponse(baseUrl + "/api/descargas/archivo?token=" + token, segundos,
                ArchivoService.nombreDescarga(libro, tipo));
    }

    @Transactional(readOnly = true)
    public ArchivoService.Descargable archivo(String token) {
        Long libroId = jwtService.validarDescarga(token)
                .orElseThrow(() -> ApiException.noAutorizado("El enlace de descarga no es válido o ya expiró. Genera uno nuevo desde la app."));
        Libro libro = libroRepository.findById(libroId).orElseThrow(() -> ApiException.noEncontrado("Libro no encontrado"));
        return archivoService.leer(libro);
    }
}
