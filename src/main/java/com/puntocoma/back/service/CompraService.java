package com.puntocoma.back.service;

import com.puntocoma.back.dto.CheckoutRequest;
import com.puntocoma.back.dto.CompraResponse;
import com.puntocoma.back.dto.LibroDigitalResponse;
import com.puntocoma.back.dto.LibroResponse;
import com.puntocoma.back.entity.*;
import com.puntocoma.back.exception.ApiException;
import com.puntocoma.back.repository.CarritoItemRepository;
import com.puntocoma.back.repository.CompraRepository;
import com.puntocoma.back.repository.LibroRepository;
import com.puntocoma.back.repository.UsuarioRepository;
import com.puntocoma.back.security.UsuarioAutenticado;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.*;

/** HU-07 / CU-07: checkout con pago simulado y registro de la compra. */
@Service
public class CompraService {

    private final CompraRepository compraRepository;
    private final CarritoItemRepository carritoRepository;
    private final LibroRepository libroRepository;
    private final UsuarioRepository usuarioRepository;
    private final LibroService libroService;
    private final PagoSimuladoService pagoService;

    public CompraService(CompraRepository compraRepository, CarritoItemRepository carritoRepository,
                         LibroRepository libroRepository, UsuarioRepository usuarioRepository,
                         LibroService libroService, PagoSimuladoService pagoService) {
        this.compraRepository = compraRepository;
        this.carritoRepository = carritoRepository;
        this.libroRepository = libroRepository;
        this.usuarioRepository = usuarioRepository;
        this.libroService = libroService;
        this.pagoService = pagoService;
    }

    @Transactional
    public CompraResponse checkout(CheckoutRequest req, Long usuarioId) {
        List<CarritoItem> carrito = carritoRepository.findByUsuarioIdOrderByFechaAgregadoAscIdAsc(usuarioId);
        if (carrito.isEmpty()) {
            throw ApiException.badRequest("Tu carrito está vacío");
        }
        boolean hayFisicos = carrito.stream().anyMatch(ci -> ci.getLibro().getFormato() == FormatoLibro.FISICO);
        ModalidadEntrega modalidad;
        if (hayFisicos) {
            if (req.modalidadEntrega() == null || req.modalidadEntrega() == ModalidadEntrega.DIGITAL) {
                throw ApiException.badRequest("Elige cómo recibir tus libros físicos: envío postal o retiro en local");
            }
            modalidad = req.modalidadEntrega();
        } else {
            modalidad = ModalidadEntrega.DIGITAL;
        }

        // Bloquea los libros (en orden de id para evitar interbloqueos) y revisa stock antes de cobrar.
        SortedSet<Long> ids = new TreeSet<>();
        carrito.forEach(ci -> ids.add(ci.getLibro().getId()));
        Map<Long, Libro> libros = new HashMap<>();
        for (Long id : ids) {
            libros.put(id, libroRepository.findActivoParaActualizar(id)
                    .orElseThrow(() -> ApiException.conflicto("Un libro de tu carrito ya no está disponible; revísalo")));
        }
        for (CarritoItem ci : carrito) {
            Libro l = libros.get(ci.getLibro().getId());
            String aviso = CarritoService.avisoDisponibilidad(l, ci.getCantidad());
            if (aviso != null) {
                throw ApiException.conflicto("\"" + l.getTitulo() + "\": " + aviso + ". Actualiza tu carrito.");
            }
            if (l.getFormato() == FormatoLibro.DIGITAL && compraRepository.haComprado(usuarioId, l.getId())) {
                throw ApiException.conflicto("Ya compraste \"" + l.getTitulo() + "\"; quítalo de tu carrito");
            }
        }

        String metodoPago = pagoService.cobrar(req.pago()); // lanza error si el pago se rechaza

        Compra compra = new Compra();
        compra.setUsuario(usuarioRepository.getReferenceById(usuarioId));
        compra.setModalidadEntrega(modalidad);
        compra.setMetodoPago(metodoPago);
        compra.setEstado(EstadoCompra.PAGADA);
        compra.setEstadoEntrega(modalidad == ModalidadEntrega.DIGITAL ? EstadoEntrega.ENTREGADA : EstadoEntrega.PENDIENTE);
        BigDecimal subtotal = BigDecimal.ZERO;
        for (CarritoItem ci : carrito) {
            Libro l = libros.get(ci.getLibro().getId());
            CompraItem item = new CompraItem();
            item.setLibro(l);
            item.setTitulo(l.getTitulo());
            item.setAutor(l.getAutor());
            item.setFormato(l.getFormato());
            item.setPrecioUnitario(l.getPrecio());
            item.setCantidad(ci.getCantidad());
            item.setSubtotal(l.getPrecio().multiply(BigDecimal.valueOf(ci.getCantidad())));
            compra.agregarItem(item);
            subtotal = subtotal.add(item.getSubtotal());

            l.setStock(l.getStock() - ci.getCantidad());
            libroService.recalcularEstado(l);
        }
        compra.setSubtotal(subtotal);
        compra.setEnvio(BigDecimal.ZERO);
        compra.setTotal(subtotal);
        compraRepository.save(compra);
        compra.setReferencia(String.format("TK-%06d", compra.getId()));
        carritoRepository.vaciar(usuarioId);
        return CompraResponse.de(compra);
    }

    @Transactional(readOnly = true)
    public List<CompraResponse> misCompras(Long usuarioId) {
        return compraRepository.findByUsuarioIdOrderByFechaDescIdDesc(usuarioId).stream().map(CompraResponse::de).toList();
    }

    @Transactional(readOnly = true)
    public CompraResponse detalle(Long id, UsuarioAutenticado actual) {
        Compra c = compraRepository.findWithItemsById(id).orElseThrow(() -> ApiException.noEncontrado("Compra no encontrada"));
        if (!actual.esStaff() && !Objects.equals(c.getUsuario().getId(), actual.id())) {
            throw ApiException.prohibido("No puedes ver esta compra");
        }
        return CompraResponse.de(c);
    }

    /** HU-08 / CU-08: "Mis libros" digitales comprados (uno por libro aunque se haya comprado antes). */
    @Transactional(readOnly = true)
    public List<LibroDigitalResponse> librosDigitales(Long usuarioId) {
        Map<Long, LibroDigitalResponse> porLibro = new LinkedHashMap<>();
        for (CompraItem ci : compraRepository.itemsPorFormato(usuarioId, FormatoLibro.DIGITAL)) {
            Libro l = ci.getLibro();
            porLibro.putIfAbsent(l.getId(), new LibroDigitalResponse(LibroResponse.de(l), ci.getCompra().getId(),
                    ci.getCompra().getReferencia(), ci.getCompra().getFecha(),
                    l.getArchivoTipo() != null ? l.getArchivoTipo() : ArchivoTipo.PDF, l.getArchivoRuta() != null));
        }
        return new ArrayList<>(porLibro.values());
    }

    @Transactional(readOnly = true)
    public boolean haComprado(Long usuarioId, Long libroId) {
        return compraRepository.haComprado(usuarioId, libroId);
    }
}
