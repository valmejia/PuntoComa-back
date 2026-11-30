package com.puntocoma.back.controller;

import com.puntocoma.back.dto.EnlaceDescargaResponse;
import com.puntocoma.back.security.UsuarioAutenticado;
import com.puntocoma.back.service.ArchivoService;
import com.puntocoma.back.service.DescargaService;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.nio.charset.StandardCharsets;

/** HU-08: descarga de libros digitales en dos pasos (enlace temporal + archivo). */
@RestController
@RequestMapping("/api/descargas")
public class DescargaController {

    private final DescargaService descargaService;

    public DescargaController(DescargaService descargaService) {
        this.descargaService = descargaService;
    }

    /** Requiere sesión: verifica la compra y devuelve un enlace válido por unos minutos. */
    @PostMapping("/{libroId}/enlace")
    public EnlaceDescargaResponse enlace(@PathVariable Long libroId, @AuthenticationPrincipal UsuarioAutenticado actual) {
        String base = ServletUriComponentsBuilder.fromCurrentContextPath().build().toUriString();
        return descargaService.enlace(libroId, actual, base);
    }

    /** Público, pero sólo funciona con el token del enlace. Se puede abrir en el navegador del teléfono. */
    @GetMapping("/archivo")
    public ResponseEntity<byte[]> archivo(@RequestParam String token) {
        ArchivoService.Descargable d = descargaService.archivo(token);
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(d.mediaType()))
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename(d.nombre(), StandardCharsets.UTF_8).build().toString())
                .header(HttpHeaders.CACHE_CONTROL, "no-store")
                .body(d.contenido());
    }
}
