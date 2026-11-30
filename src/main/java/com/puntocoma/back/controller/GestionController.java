package com.puntocoma.back.controller;

import com.puntocoma.back.dto.CompraResponse;
import com.puntocoma.back.dto.EnlaceDescargaResponse;
import com.puntocoma.back.dto.LibroResponse;
import com.puntocoma.back.dto.PanelDtos;
import com.puntocoma.back.entity.EstadoEntrega;
import com.puntocoma.back.entity.FormatoLibro;
import com.puntocoma.back.exception.ApiException;
import com.puntocoma.back.reportes.ReporteService;
import com.puntocoma.back.repository.UsuarioRepository;
import com.puntocoma.back.security.JwtService;
import com.puntocoma.back.security.UsuarioAutenticado;
import com.puntocoma.back.service.*;
import io.jsonwebtoken.Claims;
import jakarta.validation.Valid;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;

/** Panel de administración (HU-10), inventario (HU-11) y reportes PDF (HU-12). Sólo VENDEDOR y ADMIN. */
@RestController
public class GestionController {

    private static final long REPORTE_SEGUNDOS = 300;

    private final PanelService panelService;
    private final VentaService ventaService;
    private final CompraService compraService;
    private final LibroService libroService;
    private final ReporteService reporteService;
    private final JwtService jwtService;
    private final UsuarioRepository usuarioRepository;

    public GestionController(PanelService panelService, VentaService ventaService, CompraService compraService,
                             LibroService libroService, ReporteService reporteService, JwtService jwtService,
                             UsuarioRepository usuarioRepository) {
        this.panelService = panelService;
        this.ventaService = ventaService;
        this.compraService = compraService;
        this.libroService = libroService;
        this.reporteService = reporteService;
        this.jwtService = jwtService;
        this.usuarioRepository = usuarioRepository;
    }

    private Periodo periodo(String tipo, LocalDate desde, LocalDate hasta) {
        return Periodo.de(tipo, desde, hasta, panelService.hoy());
    }

    /** Indicadores del panel. periodo=MES|TRIMESTRE|ANIO o desde/hasta (yyyy-MM-dd). */
    @GetMapping("/api/panel/resumen")
    @PreAuthorize("hasAnyRole('VENDEDOR','ADMIN')")
    public PanelDtos.Resumen resumen(@RequestParam(required = false) String periodo,
                                     @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate desde,
                                     @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate hasta) {
        return panelService.resumen(periodo(periodo, desde, hasta));
    }

    /** HU-10: ventas con filtros por fecha, estado de entrega y formato. */
    @GetMapping("/api/ventas")
    @PreAuthorize("hasAnyRole('VENDEDOR','ADMIN')")
    public List<CompraResponse> ventas(@RequestParam(required = false) String periodo,
                                       @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate desde,
                                       @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate hasta,
                                       @RequestParam(required = false) EstadoEntrega estado,
                                       @RequestParam(required = false) FormatoLibro formato) {
        return ventaService.listar(periodo(periodo, desde, hasta), estado, formato);
    }

    @GetMapping("/api/ventas/{id}")
    @PreAuthorize("hasAnyRole('VENDEDOR','ADMIN')")
    public CompraResponse venta(@PathVariable Long id, @AuthenticationPrincipal UsuarioAutenticado actual) {
        return compraService.detalle(id, actual);
    }

    @PutMapping("/api/ventas/{id}/entrega")
    @PreAuthorize("hasAnyRole('VENDEDOR','ADMIN')")
    public CompraResponse entrega(@PathVariable Long id, @Valid @RequestBody PanelDtos.EntregaRequest req) {
        return ventaService.cambiarEntrega(id, req.estado());
    }

    /** HU-11: ajuste rápido de stock ("Reabastecer"). Dueño del libro, vendedor o admin. */
    @PatchMapping("/api/libros/{id}/stock")
    public LibroResponse stock(@PathVariable Long id, @Valid @RequestBody PanelDtos.StockRequest req,
                               @AuthenticationPrincipal UsuarioAutenticado actual) {
        return libroService.cambiarStock(id, req.stock(), actual);
    }

    /** HU-12: enlace temporal para descargar el reporte en el navegador del teléfono. */
    @PostMapping("/api/reportes/enlace")
    @PreAuthorize("hasAnyRole('VENDEDOR','ADMIN')")
    public EnlaceDescargaResponse enlaceReporte(@Valid @RequestBody PanelDtos.ReporteRequest req,
                                                @AuthenticationPrincipal UsuarioAutenticado actual) {
        ReporteService.Tipo tipo = ReporteService.tipo(req.tipo());
        Periodo p = periodo(req.periodo(), req.desde(), req.hasta());
        String nombre = usuarioRepository.findById(actual.id()).map(u -> u.getNombre()).orElse(actual.email());
        String token = jwtService.generarTokenReporte(tipo.name(), p.desde().toString(), p.hasta().toString(), nombre, REPORTE_SEGUNDOS);
        String base = ServletUriComponentsBuilder.fromCurrentContextPath().build().toUriString();
        return new EnlaceDescargaResponse(base + "/api/reportes/archivo?token=" + token, REPORTE_SEGUNDOS, ReporteService.nombreArchivo(tipo, p));
    }

    /** Público con token del enlace. */
    @GetMapping("/api/reportes/archivo")
    public ResponseEntity<byte[]> archivoReporte(@RequestParam String token) {
        Claims c = jwtService.validarReporte(token)
                .orElseThrow(() -> ApiException.noAutorizado("El enlace del reporte no es válido o ya expiró. Genera uno nuevo."));
        ReporteService.Tipo tipo = ReporteService.tipo(c.get("tipo", String.class));
        Periodo p = Periodo.de(null, LocalDate.parse(c.get("desde", String.class)), LocalDate.parse(c.get("hasta", String.class)), panelService.hoy());
        return pdf(reporteService.generar(tipo, p, c.get("por", String.class)), ReporteService.nombreArchivo(tipo, p));
    }

    /** Descarga directa con el header Authorization (Postman / pruebas). */
    @GetMapping("/api/reportes/{tipo}")
    @PreAuthorize("hasAnyRole('VENDEDOR','ADMIN')")
    public ResponseEntity<byte[]> reporte(@PathVariable String tipo, @RequestParam(required = false) String periodo,
                                          @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate desde,
                                          @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate hasta,
                                          @AuthenticationPrincipal UsuarioAutenticado actual) {
        ReporteService.Tipo t = ReporteService.tipo(tipo);
        Periodo p = periodo(periodo, desde, hasta);
        String nombre = usuarioRepository.findById(actual.id()).map(u -> u.getNombre()).orElse(actual.email());
        return pdf(reporteService.generar(t, p, nombre), ReporteService.nombreArchivo(t, p));
    }

    private static ResponseEntity<byte[]> pdf(byte[] contenido, String nombre) {
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_PDF)
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(nombre, StandardCharsets.UTF_8).build().toString())
                .header(HttpHeaders.CACHE_CONTROL, "no-store")
                .body(contenido);
    }
}
