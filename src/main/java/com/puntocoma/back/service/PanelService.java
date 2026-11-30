package com.puntocoma.back.service;

import com.puntocoma.back.dto.PanelDtos;
import com.puntocoma.back.dto.PrestamoResponse;
import com.puntocoma.back.entity.*;
import com.puntocoma.back.repository.LibroRepository;
import com.puntocoma.back.repository.UsuarioRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.util.*;

/** HU-10: indicadores del panel de administración (Figma "Panel de Administración" y "Ventas y Reportes"). */
@Service
public class PanelService {

    public static final int UMBRAL_BAJO_STOCK = 2;
    private static final String[] DIAS = {"L", "M", "X", "J", "V", "S", "D"};

    private final VentaService ventaService;
    private final PrestamoService prestamoService;
    private final LibroRepository libroRepository;
    private final UsuarioRepository usuarioRepository;
    private final Clock clock;

    public PanelService(VentaService ventaService, PrestamoService prestamoService, LibroRepository libroRepository,
                        UsuarioRepository usuarioRepository, Clock clock) {
        this.ventaService = ventaService;
        this.prestamoService = prestamoService;
        this.libroRepository = libroRepository;
        this.usuarioRepository = usuarioRepository;
        this.clock = clock;
    }

    public LocalDate hoy() {
        return LocalDate.now(clock);
    }

    @Transactional(readOnly = true)
    public PanelDtos.Resumen resumen(Periodo p) {
        LocalDate hoy = hoy();
        List<Compra> compras = ventaService.compras(p);
        List<Compra> anteriores = ventaService.compras(p.anterior());
        List<PrestamoResponse> prestamos = prestamoService.todos(null);
        List<Libro> libros = libroRepository.findAll().stream().filter(Libro::isActivo).toList();

        // Ventas
        BigDecimal total = suma(compras.stream().map(Compra::getTotal).toList());
        BigDecimal totalAnterior = suma(anteriores.stream().map(Compra::getTotal).toList());
        BigDecimal fisico = BigDecimal.ZERO, digital = BigDecimal.ZERO;
        long articulos = 0;
        for (Compra c : compras) {
            for (CompraItem i : c.getItems()) {
                articulos += i.getCantidad();
                if (i.getFormato() == FormatoLibro.DIGITAL) digital = digital.add(i.getSubtotal());
                else fisico = fisico.add(i.getSubtotal());
            }
        }
        Double cambio = totalAnterior.signum() == 0 ? null
                : total.subtract(totalAnterior).multiply(BigDecimal.valueOf(100)).divide(totalAnterior, 1, RoundingMode.HALF_UP).doubleValue();
        long pendientes = compras.stream().filter(c -> c.getEstadoEntrega() != EstadoEntrega.ENTREGADA).count();

        // Préstamos y multas
        long activos = prestamos.stream().filter(x -> !"DEVUELTO".equals(x.estado())).count();
        long vencidos = prestamos.stream().filter(x -> "VENCIDO".equals(x.estado())).count();
        long retornosHoy = prestamos.stream().filter(x -> "ACTIVO".equals(x.estado()) && hoy.equals(x.fechaDevolucionEsperada())).count();
        long nuevos = prestamos.stream().filter(x -> p.contiene(x.fechaPrestamo())).count();
        BigDecimal cobradas = suma(prestamos.stream().filter(x -> "DEVUELTO".equals(x.estado()) && p.contiene(x.fechaDevolucionReal()))
                .map(PrestamoResponse::multa).toList());
        BigDecimal porCobrar = suma(prestamos.stream().filter(x -> "VENCIDO".equals(x.estado())).map(PrestamoResponse::multa).toList());

        // Catálogo
        long ejemplares = libros.stream().mapToLong(Libro::getStock).sum();
        long bajo = libros.stream().filter(l -> l.getStock() > 0 && l.getStock() <= UMBRAL_BAJO_STOCK).count();
        long agotados = libros.stream().filter(l -> l.getStock() == 0).count();
        long digitales = libros.stream().filter(l -> l.getFormato() == FormatoLibro.DIGITAL).count();
        List<PanelDtos.StockBajo> stockBajo = libros.stream().filter(l -> l.getStock() <= UMBRAL_BAJO_STOCK)
                .sorted(Comparator.comparingInt(Libro::getStock).thenComparing(Libro::getTitulo)).limit(6)
                .map(l -> new PanelDtos.StockBajo(l.getId(), l.getTitulo(), l.getAutor(), l.getFormato().name(), l.getStock())).toList();

        // Usuarios
        List<Usuario> usuarios = usuarioRepository.findAll();
        long nuevosUsuarios = usuarios.stream().filter(u -> p.contiene(u.getFechaRegistro())).count();

        return new PanelDtos.Resumen(
                new PanelDtos.PeriodoDto(p.desde(), p.hasta(), p.etiqueta()),
                new PanelDtos.Ventas(total, compras.size(), articulos, fisico, digital, cambio, pendientes),
                new PanelDtos.Multas(cobradas, porCobrar),
                new PanelDtos.Prestamos(activos, vencidos, retornosHoy, nuevos),
                new PanelDtos.Catalogo(libros.size(), ejemplares, bajo, agotados, digitales),
                new PanelDtos.Usuarios(usuarios.size(), nuevosUsuarios),
                diario(hoy), semanal(hoy), movimientos(prestamos), stockBajo);
    }

    /** Ventas de los últimos 7 días (incluido hoy). */
    private List<PanelDtos.Dia> diario(LocalDate hoy) {
        Periodo semana = new Periodo(hoy.minusDays(6), hoy, "7 días");
        Map<LocalDate, BigDecimal> porDia = new TreeMap<>();
        for (int i = 0; i < 7; i++) porDia.put(semana.desde().plusDays(i), BigDecimal.ZERO);
        for (Compra c : ventaService.compras(semana)) porDia.merge(c.getFecha().toLocalDate(), c.getTotal(), BigDecimal::add);
        return porDia.entrySet().stream()
                .map(e -> new PanelDtos.Dia(e.getKey(), DIAS[e.getKey().getDayOfWeek().getValue() - 1], e.getValue())).toList();
    }

    /** Últimas 4 semanas (bloques de 7 días que terminan hoy), físico vs digital. */
    private List<PanelDtos.Semana> semanal(LocalDate hoy) {
        List<PanelDtos.Semana> semanas = new ArrayList<>();
        for (int s = 3; s >= 0; s--) {
            LocalDate fin = hoy.minusDays(7L * s);
            Periodo p = new Periodo(fin.minusDays(6), fin, "");
            BigDecimal f = BigDecimal.ZERO, d = BigDecimal.ZERO;
            for (Compra c : ventaService.compras(p)) {
                for (CompraItem i : c.getItems()) {
                    if (i.getFormato() == FormatoLibro.DIGITAL) d = d.add(i.getSubtotal());
                    else f = f.add(i.getSubtotal());
                }
            }
            semanas.add(new PanelDtos.Semana("S" + (4 - s), p.desde(), p.hasta(), f, d));
        }
        return semanas;
    }

    /** Últimos movimientos: ventas, préstamos y devoluciones. */
    private List<PanelDtos.Movimiento> movimientos(List<PrestamoResponse> prestamos) {
        List<PanelDtos.Movimiento> m = new ArrayList<>();
        for (Compra c : ventaService.compras(new Periodo(hoy().minusDays(60), hoy(), ""))) {
            String titulo = c.getItems().isEmpty() ? c.getReferencia() : c.getItems().get(0).getTitulo()
                    + (c.getItems().size() > 1 ? " y " + (c.getItems().size() - 1) + " más" : "");
            m.add(new PanelDtos.Movimiento("VENTA", c.getId(), c.getFecha(), titulo,
                    c.getReferencia() + " · " + c.getUsuario().getNombre(), c.getTotal()));
        }
        for (PrestamoResponse p : prestamos) {
            m.add(new PanelDtos.Movimiento("PRESTAMO", p.id(), p.fechaPrestamo().atStartOfDay(), p.libro().titulo(),
                    "Préstamo a " + p.usuario().nombre(), null));
            if (p.fechaDevolucionReal() != null) {
                m.add(new PanelDtos.Movimiento("DEVOLUCION", p.id(), p.fechaDevolucionReal().atTime(23, 59), p.libro().titulo(),
                        "Devuelto por " + p.usuario().nombre(), p.multa().signum() > 0 ? p.multa() : null));
            }
        }
        m.sort(Comparator.comparing(PanelDtos.Movimiento::fecha).reversed());
        return m.stream().limit(8).toList();
    }

    private static BigDecimal suma(List<BigDecimal> valores) {
        return valores.stream().filter(Objects::nonNull).reduce(BigDecimal.ZERO, BigDecimal::add);
    }
}
