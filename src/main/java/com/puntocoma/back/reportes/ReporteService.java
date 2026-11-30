package com.puntocoma.back.reportes;

import com.puntocoma.back.dto.PanelDtos;
import com.puntocoma.back.dto.PrestamoResponse;
import com.puntocoma.back.entity.*;
import com.puntocoma.back.exception.ApiException;
import com.puntocoma.back.repository.CompraRepository;
import com.puntocoma.back.repository.LibroRepository;
import com.puntocoma.back.repository.PrestamoRepository;
import com.puntocoma.back.repository.UsuarioRepository;
import com.puntocoma.back.service.PanelService;
import com.puntocoma.back.service.Periodo;
import com.puntocoma.back.service.PrestamoService;
import com.puntocoma.back.service.VentaService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;

import static com.puntocoma.back.reportes.PdfDocumento.Columna.der;
import static com.puntocoma.back.reportes.PdfDocumento.Columna.izq;

/** HU-12 / CU-12 (CA-05): reportes PDF de ventas, préstamos, usuarios, inventario y consolidado. */
@Service
public class ReporteService {

    public enum Tipo { VENTAS, PRESTAMOS, USUARIOS, INVENTARIO, GENERAL }

    private static final DateTimeFormatter F = DateTimeFormatter.ofPattern("dd/MM/yyyy");
    private static final DateTimeFormatter FH = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm");
    private static final Map<Tipo, String> TITULOS = Map.of(
            Tipo.VENTAS, "Reporte de ventas", Tipo.PRESTAMOS, "Reporte de préstamos", Tipo.USUARIOS, "Reporte de usuarios",
            Tipo.INVENTARIO, "Reporte de inventario", Tipo.GENERAL, "Reporte consolidado");

    private final VentaService ventaService;
    private final PrestamoService prestamoService;
    private final PanelService panelService;
    private final LibroRepository libroRepository;
    private final UsuarioRepository usuarioRepository;
    private final CompraRepository compraRepository;
    private final PrestamoRepository prestamoRepository;

    public ReporteService(VentaService ventaService, PrestamoService prestamoService, PanelService panelService,
                          LibroRepository libroRepository, UsuarioRepository usuarioRepository,
                          CompraRepository compraRepository, PrestamoRepository prestamoRepository) {
        this.ventaService = ventaService;
        this.prestamoService = prestamoService;
        this.panelService = panelService;
        this.libroRepository = libroRepository;
        this.usuarioRepository = usuarioRepository;
        this.compraRepository = compraRepository;
        this.prestamoRepository = prestamoRepository;
    }

    public static Tipo tipo(String t) {
        try {
            return Tipo.valueOf(t.trim().toUpperCase(Locale.ROOT));
        } catch (RuntimeException e) {
            throw ApiException.badRequest("Tipo de reporte inválido. Usa VENTAS, PRESTAMOS, USUARIOS, INVENTARIO o GENERAL");
        }
    }

    public static String nombreArchivo(Tipo t, Periodo p) {
        return "reporte-" + t.name().toLowerCase(Locale.ROOT) + "-" + p.desde() + "_" + p.hasta() + ".pdf";
    }

    @Transactional(readOnly = true)
    public byte[] generar(Tipo tipo, Periodo p, String generadoPor) {
        String subtitulo = tipo == Tipo.INVENTARIO || tipo == Tipo.USUARIOS
                ? "Corte al " + panelService.hoy().format(F)
                : p.desde().format(F) + " al " + p.hasta().format(F);
        String pie = "Generado el " + LocalDateTime.now().format(FH) + " por " + generadoPor + " · Punto&Coma";
        try (PdfDocumento pdf = new PdfDocumento(TITULOS.get(tipo), subtitulo, pie)) {
            switch (tipo) {
                case VENTAS -> ventas(pdf, p, true);
                case PRESTAMOS -> prestamos(pdf, p, true);
                case USUARIOS -> usuarios(pdf, p);
                case INVENTARIO -> inventario(pdf);
                case GENERAL -> {
                    general(pdf, p);
                    ventas(pdf, p, false);
                    prestamos(pdf, p, false);
                    usuarios(pdf, p);
                }
            }
            return pdf.terminar();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private void general(PdfDocumento pdf, Periodo p) throws IOException {
        PanelDtos.Resumen r = panelService.resumen(p);
        pdf.seccion("Resumen del periodo · " + r.periodo().etiqueta());
        pdf.tarjetas(List.of(
                new String[]{dinero(r.ventas().total()), "Ingresos por ventas"},
                new String[]{String.valueOf(r.ventas().compras()), "Compras"},
                new String[]{String.valueOf(r.prestamos().nuevos()), "Préstamos nuevos"},
                new String[]{dinero(r.multas().cobradas()), "Multas cobradas"}));
        pdf.tarjetas(List.of(
                new String[]{String.valueOf(r.catalogo().titulos()), "Títulos en catálogo"},
                new String[]{String.valueOf(r.catalogo().bajoStock() + r.catalogo().agotados()), "Bajo stock o agotados"},
                new String[]{String.valueOf(r.usuarios().total()), "Usuarios registrados"},
                new String[]{String.valueOf(r.usuarios().nuevos()), "Usuarios nuevos"}));
    }

    private void ventas(PdfDocumento pdf, Periodo p, boolean conTarjetas) throws IOException {
        List<Compra> compras = ventaService.compras(p);
        BigDecimal total = BigDecimal.ZERO, fisico = BigDecimal.ZERO, digital = BigDecimal.ZERO;
        long articulos = 0;
        Map<String, long[]> unidades = new HashMap<>();
        Map<String, BigDecimal> ingresos = new HashMap<>();
        for (Compra c : compras) {
            total = total.add(c.getTotal());
            for (CompraItem i : c.getItems()) {
                articulos += i.getCantidad();
                if (i.getFormato() == FormatoLibro.DIGITAL) digital = digital.add(i.getSubtotal());
                else fisico = fisico.add(i.getSubtotal());
                unidades.computeIfAbsent(i.getTitulo(), k -> new long[1])[0] += i.getCantidad();
                ingresos.merge(i.getTitulo(), i.getSubtotal(), BigDecimal::add);
            }
        }
        if (conTarjetas) {
            pdf.tarjetas(List.of(
                    new String[]{dinero(total), "Ingresos totales"},
                    new String[]{String.valueOf(compras.size()), "Compras"},
                    new String[]{dinero(fisico), "Libros físicos"},
                    new String[]{dinero(digital), "Licencias digitales"}));
        }
        pdf.seccion("Ventas (" + compras.size() + ")");
        List<String[]> filas = new ArrayList<>();
        for (Compra c : compras) {
            int art = c.getItems().stream().mapToInt(CompraItem::getCantidad).sum();
            filas.add(new String[]{c.getReferencia(), c.getFecha().format(FH), c.getUsuario().getNombre(), String.valueOf(art),
                    entrega(c), dinero(c.getTotal())});
        }
        pdf.tabla(List.of(izq("Folio", 70), izq("Fecha", 85), izq("Cliente", 130), der("Art.", 35), izq("Entrega", 90), der("Total", 70)), filas);
        pdf.total("Total del periodo:", dinero(total) + "  ·  " + articulos + " artículos");

        if (!unidades.isEmpty()) {
            pdf.seccion("Libros más vendidos");
            List<String[]> top = unidades.entrySet().stream()
                    .sorted((a, b) -> Long.compare(b.getValue()[0], a.getValue()[0]))
                    .limit(10)
                    .map(e -> new String[]{e.getKey(), String.valueOf(e.getValue()[0]), dinero(ingresos.get(e.getKey()))})
                    .toList();
            pdf.tabla(List.of(izq("Título", 300), der("Unidades", 70), der("Ingresos", 90)), top);
        }
    }

    private void prestamos(PdfDocumento pdf, Periodo p, boolean conTarjetas) throws IOException {
        List<PrestamoResponse> todos = prestamoService.todos(null);
        List<PrestamoResponse> periodo = todos.stream().filter(x -> p.contiene(x.fechaPrestamo())).toList();
        BigDecimal multas = todos.stream().filter(x -> "DEVUELTO".equals(x.estado()) && p.contiene(x.fechaDevolucionReal()))
                .map(PrestamoResponse::multa).reduce(BigDecimal.ZERO, BigDecimal::add);
        if (conTarjetas) {
            pdf.tarjetas(List.of(
                    new String[]{String.valueOf(periodo.size()), "Préstamos en el periodo"},
                    new String[]{String.valueOf(todos.stream().filter(x -> !"DEVUELTO".equals(x.estado())).count()), "Activos hoy"},
                    new String[]{String.valueOf(todos.stream().filter(x -> "VENCIDO".equals(x.estado())).count()), "Vencidos hoy"},
                    new String[]{dinero(multas), "Multas cobradas"}));
        }
        pdf.seccion("Préstamos (" + periodo.size() + ")");
        List<String[]> filas = periodo.stream().map(x -> new String[]{
                x.libro().titulo(), x.usuario().nombre(), x.fechaPrestamo().format(F), x.fechaDevolucionEsperada().format(F),
                x.fechaDevolucionReal() == null ? "—" : x.fechaDevolucionReal().format(F), estadoPrestamo(x.estado()),
                x.multa().signum() > 0 ? dinero(x.multa()) : "—"}).toList();
        pdf.tabla(List.of(izq("Libro", 130), izq("Lector", 100), izq("Préstamo", 62), izq("Límite", 62), izq("Devuelto", 62),
                izq("Estado", 58), der("Multa", 55)), filas);
        pdf.total("Multas cobradas en el periodo:", dinero(multas));
    }

    private void usuarios(PdfDocumento pdf, Periodo p) throws IOException {
        List<Usuario> usuarios = usuarioRepository.findAll().stream().sorted(Comparator.comparing(Usuario::getId)).toList();
        long nuevos = usuarios.stream().filter(u -> p.contiene(u.getFechaRegistro())).count();
        pdf.seccion("Usuarios (" + usuarios.size() + ")");
        pdf.tarjetas(List.of(
                new String[]{String.valueOf(usuarios.size()), "Usuarios registrados"},
                new String[]{String.valueOf(nuevos), "Nuevos en el periodo"},
                new String[]{String.valueOf(usuarios.stream().filter(u -> u.getRol() != Rol.USUARIO).count()), "Vendedores y admins"},
                new String[]{String.valueOf(usuarios.stream().filter(u -> !u.isActivo()).count()), "Cuentas bloqueadas"}));
        List<String[]> filas = usuarios.stream().map(u -> new String[]{
                u.getNombre(), u.getEmail(), rol(u.getRol()), u.isActivo() ? "Activo" : "Bloqueado",
                u.getFechaRegistro() == null ? "—" : u.getFechaRegistro().toLocalDate().format(F),
                String.valueOf(compraRepository.countByUsuarioId(u.getId())),
                String.valueOf(prestamoRepository.countByUsuarioId(u.getId()))}).toList();
        pdf.tabla(List.of(izq("Nombre", 105), izq("Email", 135), izq("Rol", 68), izq("Estado", 52), izq("Registro", 58),
                der("Compras", 55), der("Prést.", 45)), filas);
    }

    private void inventario(PdfDocumento pdf) throws IOException {
        List<Libro> libros = libroRepository.findAll().stream().filter(Libro::isActivo)
                .sorted(Comparator.comparingInt(Libro::getStock).thenComparing(Libro::getTitulo)).toList();
        pdf.tarjetas(List.of(
                new String[]{String.valueOf(libros.size()), "Títulos activos"},
                new String[]{String.valueOf(libros.stream().mapToLong(Libro::getStock).sum()), "Ejemplares / licencias"},
                new String[]{String.valueOf(libros.stream().filter(l -> l.getStock() > 0 && l.getStock() <= PanelService.UMBRAL_BAJO_STOCK).count()), "Bajo stock (1-2)"},
                new String[]{String.valueOf(libros.stream().filter(l -> l.getStock() == 0).count()), "Agotados o prestados"}));
        pdf.seccion("Inventario (" + libros.size() + " títulos)");
        List<String[]> filas = libros.stream().map(l -> new String[]{
                l.getTitulo(), l.getAutor(), l.getFormato() == FormatoLibro.DIGITAL ? "Digital" : "Físico",
                switch (l.getTipo()) { case VENTA -> "Venta"; case PRESTAMO -> "Préstamo"; case AMBOS -> "Ambos"; },
                l.getPrecio() == null ? "—" : dinero(l.getPrecio()), String.valueOf(l.getStock()),
                switch (l.getEstado()) { case DISPONIBLE -> "Disponible"; case PRESTADO -> "Prestado"; case AGOTADO -> "Agotado"; }}).toList();
        pdf.tabla(List.of(izq("Título", 140), izq("Autor", 110), izq("Formato", 52), izq("Tipo", 55), der("Precio", 60),
                der("Stock", 40), izq("Estado", 60)), filas);
    }

    private static String dinero(BigDecimal v) {
        return "$" + String.format(Locale.US, "%,.2f", v == null ? BigDecimal.ZERO : v);
    }

    private static String entrega(Compra c) {
        String modo = switch (c.getModalidadEntrega()) { case ENVIO -> "Envío"; case RETIRO -> "Retiro"; case DIGITAL -> "Digital"; };
        String estado = switch (c.getEstadoEntrega()) {
            case PENDIENTE -> "pendiente"; case ENVIADA -> "enviada"; case LISTA_RETIRO -> "lista"; case ENTREGADA -> "entregada";
        };
        return modo + " · " + estado;
    }

    private static String estadoPrestamo(String e) {
        return switch (e) { case "ACTIVO" -> "Activo"; case "VENCIDO" -> "Vencido"; default -> "Devuelto"; };
    }

    private static String rol(Rol r) {
        return switch (r) { case USUARIO -> "Usuario"; case VENDEDOR -> "Vendedor"; case ADMIN -> "Administrador"; };
    }

    /** Fecha local para los nombres de archivo. */
    public LocalDate hoy() {
        return panelService.hoy();
    }
}
