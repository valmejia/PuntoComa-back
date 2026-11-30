package com.puntocoma.back.service;

import com.puntocoma.back.dto.AgregarCarritoRequest;
import com.puntocoma.back.dto.CarritoResponse;
import com.puntocoma.back.dto.LibroResponse;
import com.puntocoma.back.entity.CarritoItem;
import com.puntocoma.back.entity.FormatoLibro;
import com.puntocoma.back.entity.Libro;
import com.puntocoma.back.exception.ApiException;
import com.puntocoma.back.repository.CarritoItemRepository;
import com.puntocoma.back.repository.CompraRepository;
import com.puntocoma.back.repository.LibroRepository;
import com.puntocoma.back.repository.UsuarioRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;
import java.util.Objects;

/** HU-06 / CU-06: carrito de compras. */
@Service
public class CarritoService {

    public static final int MAX_POR_LIBRO = 10;

    private final CarritoItemRepository carritoRepository;
    private final LibroRepository libroRepository;
    private final UsuarioRepository usuarioRepository;
    private final CompraRepository compraRepository;

    public CarritoService(CarritoItemRepository carritoRepository, LibroRepository libroRepository,
                          UsuarioRepository usuarioRepository, CompraRepository compraRepository) {
        this.carritoRepository = carritoRepository;
        this.libroRepository = libroRepository;
        this.usuarioRepository = usuarioRepository;
        this.compraRepository = compraRepository;
    }

    @Transactional(readOnly = true)
    public CarritoResponse ver(Long usuarioId) {
        return armar(carritoRepository.findByUsuarioIdOrderByFechaAgregadoAscIdAsc(usuarioId));
    }

    @Transactional
    public CarritoResponse agregar(AgregarCarritoRequest req, Long usuarioId) {
        Libro libro = libroRepository.findByIdAndActivoTrue(req.libroId())
                .orElseThrow(() -> ApiException.noEncontrado("Libro no encontrado"));
        if (!libro.admiteVenta() || libro.getPrecio() == null) {
            throw ApiException.badRequest("Este libro no está a la venta (sólo préstamo)");
        }
        if (Objects.equals(libro.getPublicadoPor().getId(), usuarioId)) {
            throw ApiException.badRequest("No puedes comprar un libro que tú publicaste");
        }
        if (libro.getStock() <= 0) {
            throw ApiException.conflicto("El libro está agotado");
        }
        int pedida = req.cantidad() != null ? req.cantidad() : 1;
        var existente = carritoRepository.findByUsuarioIdAndLibroId(usuarioId, libro.getId());

        if (libro.getFormato() == FormatoLibro.DIGITAL) {
            if (compraRepository.haComprado(usuarioId, libro.getId())) {
                throw ApiException.conflicto("Ya compraste este libro digital; descárgalo desde tu Biblioteca");
            }
            if (existente.isPresent()) {
                throw ApiException.conflicto("Este libro digital ya está en tu carrito");
            }
            pedida = 1; // una licencia por persona
        }

        int nueva = existente.map(CarritoItem::getCantidad).orElse(0) + pedida;
        validarCantidad(libro, nueva);
        CarritoItem item = existente.orElseGet(() -> {
            CarritoItem ci = new CarritoItem();
            ci.setUsuario(usuarioRepository.getReferenceById(usuarioId));
            ci.setLibro(libro);
            return ci;
        });
        item.setCantidad(nueva);
        carritoRepository.save(item);
        return ver(usuarioId);
    }

    @Transactional
    public CarritoResponse cambiarCantidad(Long itemId, int cantidad, Long usuarioId) {
        CarritoItem item = buscar(itemId, usuarioId);
        if (item.getLibro().getFormato() == FormatoLibro.DIGITAL && cantidad != 1) {
            throw ApiException.badRequest("Los libros digitales sólo se compran de uno en uno");
        }
        validarCantidad(item.getLibro(), cantidad);
        item.setCantidad(cantidad);
        return ver(usuarioId);
    }

    @Transactional
    public CarritoResponse quitar(Long itemId, Long usuarioId) {
        carritoRepository.delete(buscar(itemId, usuarioId));
        return ver(usuarioId);
    }

    @Transactional
    public void vaciar(Long usuarioId) {
        carritoRepository.vaciar(usuarioId);
    }

    /** Calcula subtotales y revisa que cada artículo siga disponible. El envío es gratis (Figma). */
    CarritoResponse armar(List<CarritoItem> items) {
        BigDecimal subtotal = BigDecimal.ZERO;
        int articulos = 0;
        boolean requiereEntrega = false;
        boolean listo = !items.isEmpty();
        List<CarritoResponse.Item> salida = new java.util.ArrayList<>();
        for (CarritoItem ci : items) {
            Libro l = ci.getLibro();
            String aviso = avisoDisponibilidad(l, ci.getCantidad());
            BigDecimal precio = l.getPrecio() != null ? l.getPrecio() : BigDecimal.ZERO;
            BigDecimal sub = precio.multiply(BigDecimal.valueOf(ci.getCantidad()));
            if (aviso == null) {
                subtotal = subtotal.add(sub);
                articulos += ci.getCantidad();
            } else {
                listo = false;
            }
            if (l.getFormato() == FormatoLibro.FISICO) requiereEntrega = true;
            salida.add(new CarritoResponse.Item(ci.getId(), LibroResponse.de(l), ci.getCantidad(), sub, aviso == null, aviso));
        }
        return new CarritoResponse(salida, articulos, subtotal, BigDecimal.ZERO, subtotal, requiereEntrega, listo);
    }

    static String avisoDisponibilidad(Libro l, int cantidad) {
        if (!l.isActivo()) return "Este libro ya no está en el catálogo";
        if (!l.admiteVenta() || l.getPrecio() == null) return "Este libro ya no está a la venta";
        if (l.getStock() <= 0) return "Agotado";
        if (l.getStock() < cantidad) return "Sólo quedan " + l.getStock() + " ejemplares";
        return null;
    }

    private static void validarCantidad(Libro libro, int cantidad) {
        if (cantidad > MAX_POR_LIBRO) {
            throw ApiException.badRequest("Puedes llevar como máximo " + MAX_POR_LIBRO + " ejemplares del mismo libro");
        }
        if (cantidad > libro.getStock()) {
            throw ApiException.conflicto("Sólo hay " + libro.getStock() + " ejemplar(es) disponible(s)");
        }
    }

    private CarritoItem buscar(Long itemId, Long usuarioId) {
        return carritoRepository.findByIdAndUsuarioId(itemId, usuarioId)
                .orElseThrow(() -> ApiException.noEncontrado("Artículo no encontrado en tu carrito"));
    }
}
