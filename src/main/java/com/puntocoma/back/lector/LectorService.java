package com.puntocoma.back.lector;

import com.puntocoma.back.dto.LectorDtos;
import com.puntocoma.back.entity.ArchivoTipo;
import com.puntocoma.back.entity.FormatoLibro;
import com.puntocoma.back.entity.LecturaProgreso;
import com.puntocoma.back.entity.Libro;
import com.puntocoma.back.exception.ApiException;
import com.puntocoma.back.repository.LecturaProgresoRepository;
import com.puntocoma.back.repository.LibroRepository;
import com.puntocoma.back.repository.UsuarioRepository;
import com.puntocoma.back.security.UsuarioAutenticado;
import com.puntocoma.back.service.ArchivoService;
import com.puntocoma.back.service.CompraService;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.interactive.documentnavigation.outline.PDOutlineItem;
import org.apache.pdfbox.rendering.ImageType;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.MemoryCacheImageOutputStream;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.*;

/**
 * HU-09 / CU-09: visualizador integrado. El servidor abre el archivo y entrega una página a la vez
 * (texto para EPUB, imagen para PDF), así la app no necesita módulos nativos.
 */
@Service
public class LectorService {

    /** Caracteres aproximados por página de EPUB (una pantalla de teléfono). */
    static final int CARACTERES_POR_PAGINA = 1400;
    private static final float DPI = 110f;

    private final LibroRepository libroRepository;
    private final UsuarioRepository usuarioRepository;
    private final LecturaProgresoRepository progresoRepository;
    private final CompraService compraService;
    private final ArchivoService archivoService;

    /** Documentos ya procesados (LRU pequeño), por libro + archivo. */
    private final Map<String, DocumentoAbierto> cache = Collections.synchronizedMap(new LinkedHashMap<>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, DocumentoAbierto> e) {
            return size() > 12;
        }
    });

    public LectorService(LibroRepository libroRepository, UsuarioRepository usuarioRepository,
                         LecturaProgresoRepository progresoRepository, CompraService compraService,
                         ArchivoService archivoService) {
        this.libroRepository = libroRepository;
        this.usuarioRepository = usuarioRepository;
        this.progresoRepository = progresoRepository;
        this.compraService = compraService;
        this.archivoService = archivoService;
    }

    /** Documento abierto: páginas de texto (EPUB) o bytes del PDF con su número de páginas. */
    private record DocumentoAbierto(ArchivoTipo tipo, boolean muestra, List<PaginaTexto> paginasTexto, byte[] pdf, int totalPdf,
                          List<LectorDtos.Capitulo> capitulos, int totalCapitulos) {
        int total() { return tipo == ArchivoTipo.EPUB ? paginasTexto.size() : totalPdf; }
    }

    private record PaginaTexto(int capitulo, String capituloTitulo, boolean abreCapitulo, List<String> parrafos) {}

    @Transactional(readOnly = true)
    public LectorDtos.Info info(Long libroId, UsuarioAutenticado actual) {
        Libro libro = autorizar(libroId, actual);
        DocumentoAbierto doc = abrir(libro);
        var p = progresoRepository.findByUsuarioIdAndLibroId(actual.id(), libroId);
        int pagina = p.map(x -> Math.min(x.getPagina(), doc.total())).orElse(1);
        return new LectorDtos.Info(libro.getId(), libro.getTitulo(), libro.getAutor(), doc.tipo(), doc.muestra(), doc.total(),
                doc.capitulos(), pagina, porcentaje(pagina, doc.total()), p.map(LecturaProgreso::getActualizado).orElse(null));
    }

    @Transactional(readOnly = true)
    public LectorDtos.Pagina pagina(Long libroId, int numero, UsuarioAutenticado actual) {
        Libro libro = autorizar(libroId, actual);
        DocumentoAbierto doc = abrir(libro);
        if (numero < 1 || numero > doc.total()) {
            throw ApiException.badRequest("La página debe estar entre 1 y " + doc.total());
        }
        if (doc.tipo() == ArchivoTipo.EPUB) {
            PaginaTexto t = doc.paginasTexto().get(numero - 1);
            return new LectorDtos.Pagina(numero, doc.total(), doc.tipo(), t.capitulo(), doc.totalCapitulos(), t.capituloTitulo(),
                    t.abreCapitulo() ? t.capituloTitulo() : null, t.parrafos(), null, null, null);
        }
        try (PDDocument pdf = Loader.loadPDF(doc.pdf())) {
            BufferedImage img = new PDFRenderer(pdf).renderImageWithDPI(numero - 1, DPI, ImageType.RGB);
            int capitulo = 0;
            String capTitulo = null;
            for (int i = 0; i < doc.capitulos().size(); i++) {
                if (doc.capitulos().get(i).pagina() <= numero) {
                    capitulo = i + 1;
                    capTitulo = doc.capitulos().get(i).titulo();
                }
            }
            return new LectorDtos.Pagina(numero, doc.total(), doc.tipo(), capitulo, doc.totalCapitulos(), capTitulo, null, null,
                    "data:image/jpeg;base64," + Base64.getEncoder().encodeToString(jpeg(img)), img.getWidth(), img.getHeight());
        } catch (IOException | RuntimeException e) {
            throw danado();
        }
    }

    /** Guarda la posición de lectura (CU-09 paso 4). */
    @Transactional
    public LectorDtos.Progreso guardar(Long libroId, int pagina, UsuarioAutenticado actual) {
        Libro libro = autorizar(libroId, actual);
        int total = abrir(libro).total();
        LecturaProgreso p = progresoRepository.findByUsuarioIdAndLibroId(actual.id(), libroId).orElseGet(() -> {
            LecturaProgreso n = new LecturaProgreso();
            n.setUsuario(usuarioRepository.getReferenceById(actual.id()));
            n.setLibro(libro);
            return n;
        });
        p.setPagina(Math.min(Math.max(1, pagina), total));
        p.setTotalPaginas(total);
        progresoRepository.saveAndFlush(p);
        return new LectorDtos.Progreso(libroId, p.getPagina(), total, p.porcentaje(), p.getActualizado());
    }

    @Transactional(readOnly = true)
    public List<LectorDtos.Progreso> misProgresos(Long usuarioId) {
        return progresoRepository.findByUsuarioId(usuarioId).stream()
                .map(p -> new LectorDtos.Progreso(p.getLibro().getId(), p.getPagina(), p.getTotalPaginas(), p.porcentaje(), p.getActualizado()))
                .toList();
    }

    private Libro autorizar(Long libroId, UsuarioAutenticado actual) {
        Libro libro = libroRepository.findById(libroId).orElseThrow(() -> ApiException.noEncontrado("Libro no encontrado"));
        if (libro.getFormato() != FormatoLibro.DIGITAL) {
            throw ApiException.badRequest("Sólo los libros digitales se pueden leer en la app");
        }
        boolean dueno = Objects.equals(libro.getPublicadoPor().getId(), actual.id());
        if (!dueno && !actual.esStaff() && !compraService.haComprado(actual.id(), libroId)) {
            throw ApiException.prohibido("Compra este libro para leerlo en la app");
        }
        return libro;
    }

    private DocumentoAbierto abrir(Libro libro) {
        String clave = libro.getId() + ":" + libro.getArchivoRuta() + ":" + libro.getTitulo();
        DocumentoAbierto doc = cache.get(clave);
        if (doc != null) return doc;
        ArchivoService.Descargable d = archivoService.leer(libro);
        boolean muestra = libro.getArchivoRuta() == null;
        try {
            if (d.tipo() == ArchivoTipo.EPUB) {
                doc = paginarEpub(EpubParser.leer(d.contenido()), muestra);
            } else {
                try (PDDocument pdf = Loader.loadPDF(d.contenido())) {
                    List<LectorDtos.Capitulo> caps = new ArrayList<>();
                    var outline = pdf.getDocumentCatalog().getDocumentOutline();
                    if (outline != null) {
                        for (PDOutlineItem item : outline.children()) {
                            var pagina = item.findDestinationPage(pdf);
                            if (pagina != null && item.getTitle() != null) {
                                caps.add(new LectorDtos.Capitulo(item.getTitle(), pdf.getPages().indexOf(pagina) + 1));
                            }
                        }
                    }
                    if (pdf.getNumberOfPages() == 0) throw new IOException("PDF sin páginas");
                    doc = new DocumentoAbierto(ArchivoTipo.PDF, muestra, List.of(), d.contenido(), pdf.getNumberOfPages(), caps, caps.size());
                }
            }
        } catch (IOException | RuntimeException e) {
            throw danado();
        }
        cache.put(clave, doc);
        return doc;
    }

    /** Divide cada capítulo en páginas de ~1400 caracteres respetando párrafos (y frases si un párrafo es largo). */
    static DocumentoAbierto paginarEpub(List<EpubParser.Capitulo> capitulos, boolean muestra) {
        List<PaginaTexto> paginas = new ArrayList<>();
        List<LectorDtos.Capitulo> indice = new ArrayList<>();
        for (int c = 0; c < capitulos.size(); c++) {
            EpubParser.Capitulo cap = capitulos.get(c);
            indice.add(new LectorDtos.Capitulo(cap.titulo(), paginas.size() + 1));
            List<String> actual = new ArrayList<>();
            int largo = 0;
            boolean primera = true;
            List<String> trozos = new ArrayList<>();
            for (String p : cap.parrafos()) {
                if (p.equals(cap.titulo())) continue; // el título ya se muestra como encabezado
                trozos.addAll(partirParrafo(p));
            }
            for (String t : trozos) {
                if (largo + t.length() > CARACTERES_POR_PAGINA && !actual.isEmpty()) {
                    paginas.add(new PaginaTexto(c + 1, cap.titulo(), primera, List.copyOf(actual)));
                    primera = false;
                    actual.clear();
                    largo = 0;
                }
                actual.add(t);
                largo += t.length();
            }
            if (!actual.isEmpty() || primera) {
                paginas.add(new PaginaTexto(c + 1, cap.titulo(), primera, List.copyOf(actual)));
            }
        }
        return new DocumentoAbierto(ArchivoTipo.EPUB, muestra, paginas, null, 0, indice, capitulos.size());
    }

    private static List<String> partirParrafo(String p) {
        if (p.length() <= CARACTERES_POR_PAGINA) return List.of(p);
        List<String> partes = new ArrayList<>();
        StringBuilder sb = new StringBuilder();
        for (String frase : p.split("(?<=[.!?…])\\s+")) {
            if (sb.length() + frase.length() > CARACTERES_POR_PAGINA && !sb.isEmpty()) {
                partes.add(sb.toString().trim());
                sb.setLength(0);
            }
            sb.append(frase).append(' ');
        }
        if (!sb.isEmpty()) partes.add(sb.toString().trim());
        return partes;
    }

    private static byte[] jpeg(BufferedImage img) throws IOException {
        ImageWriter w = ImageIO.getImageWritersByFormatName("jpg").next();
        ImageWriteParam param = w.getDefaultWriteParam();
        param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
        param.setCompressionQuality(0.82f);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (MemoryCacheImageOutputStream ios = new MemoryCacheImageOutputStream(out)) {
            w.setOutput(ios);
            w.write(null, new IIOImage(img, null, null), param);
        } finally {
            w.dispose();
        }
        return out.toByteArray();
    }

    private static int porcentaje(int pagina, int total) {
        return total <= 0 ? 0 : (int) Math.round(pagina * 100.0 / total);
    }

    /** CU-09 flujo alterno: archivo corrupto. */
    private static ApiException danado() {
        return new ApiException(HttpStatus.UNPROCESSABLE_CONTENT, "No se pudo abrir el libro: el archivo está dañado o no es compatible. Avisa al vendedor.");
    }
}
