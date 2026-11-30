package com.puntocoma.back.service;

import com.puntocoma.back.dto.LibroResponse;
import com.puntocoma.back.entity.ArchivoTipo;
import com.puntocoma.back.entity.FormatoLibro;
import com.puntocoma.back.entity.Libro;
import com.puntocoma.back.exception.ApiException;
import com.puntocoma.back.repository.LibroRepository;
import com.puntocoma.back.security.UsuarioAutenticado;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/** Archivos PDF/EPUB de los libros digitales, guardados en disco (app.archivos.dir). */
@Service
public class ArchivoService {

    public static final long MAX_BYTES = 20L * 1024 * 1024;

    private final LibroRepository libroRepository;
    private final Path directorio;

    public ArchivoService(LibroRepository libroRepository, @Value("${app.archivos.dir}") String directorio) {
        this.libroRepository = libroRepository;
        this.directorio = Path.of(directorio).toAbsolutePath().normalize();
    }

    /** Sube o reemplaza el archivo de un libro digital (dueño, vendedor o admin). */
    @Transactional
    public LibroResponse guardar(Long libroId, MultipartFile archivo, UsuarioAutenticado actual) {
        Libro libro = libroRepository.findByIdAndActivoTrue(libroId)
                .orElseThrow(() -> ApiException.noEncontrado("Libro no encontrado"));
        if (!actual.esStaff() && !Objects.equals(libro.getPublicadoPor().getId(), actual.id())) {
            throw ApiException.prohibido("Sólo quien publicó el libro (o un vendedor/administrador) puede subir su archivo");
        }
        if (libro.getFormato() != FormatoLibro.DIGITAL) {
            throw ApiException.badRequest("Sólo los libros con formato DIGITAL llevan archivo");
        }
        if (archivo == null || archivo.isEmpty()) {
            throw ApiException.badRequest("Selecciona un archivo PDF o EPUB");
        }
        if (archivo.getSize() > MAX_BYTES) {
            throw ApiException.badRequest("El archivo no puede pesar más de 20 MB");
        }
        ArchivoTipo tipo = detectarTipo(archivo);
        try {
            Files.createDirectories(directorio);
            String nombreInterno = libro.getId() + "-" + UUID.randomUUID() + "." + tipo.name().toLowerCase(Locale.ROOT);
            Path destino = directorio.resolve(nombreInterno);
            try (InputStream in = archivo.getInputStream()) {
                Files.copy(in, destino, StandardCopyOption.REPLACE_EXISTING);
            }
            String anterior = libro.getArchivoRuta();
            libro.setArchivoRuta(nombreInterno);
            libro.setArchivoTipo(tipo);
            libro.setArchivoNombre(nombreLimpio(archivo.getOriginalFilename(), libro, tipo));
            libro.setArchivoTamano(archivo.getSize());
            if (anterior != null) Files.deleteIfExists(directorio.resolve(anterior));
        } catch (IOException e) {
            throw new UncheckedIOException("No se pudo guardar el archivo", e);
        }
        return LibroResponse.de(libro);
    }

    /** Contenido para descargar. Si el libro aún no tiene archivo, se genera una edición de muestra en PDF. */
    public Descargable leer(Libro libro) {
        if (libro.getArchivoRuta() != null) {
            Path ruta = directorio.resolve(libro.getArchivoRuta()).normalize();
            if (ruta.startsWith(directorio) && Files.exists(ruta)) {
                try {
                    return new Descargable(Files.readAllBytes(ruta), libro.getArchivoTipo(), nombreDescarga(libro, libro.getArchivoTipo()));
                } catch (IOException e) {
                    throw new UncheckedIOException(e);
                }
            }
        }
        return new Descargable(pdfDeMuestra(libro), ArchivoTipo.PDF, nombreDescarga(libro, ArchivoTipo.PDF));
    }

    public record Descargable(byte[] contenido, ArchivoTipo tipo, String nombre) {
        public String mediaType() {
            return tipo == ArchivoTipo.EPUB ? "application/epub+zip" : "application/pdf";
        }
    }

    /** Verifica el contenido real (no sólo la extensión): PDF empieza con %PDF-; EPUB es un ZIP con mimetype epub. */
    static ArchivoTipo detectarTipo(MultipartFile archivo) {
        try (InputStream in = archivo.getInputStream()) {
            byte[] cabecera = in.readNBytes(5);
            if (cabecera.length == 5 && new String(cabecera, java.nio.charset.StandardCharsets.US_ASCII).equals("%PDF-")) {
                return ArchivoTipo.PDF;
            }
        } catch (IOException e) {
            throw ApiException.badRequest("No se pudo leer el archivo");
        }
        try (ZipInputStream zip = new ZipInputStream(archivo.getInputStream())) {
            ZipEntry entrada = zip.getNextEntry();
            if (entrada != null && entrada.getName().equals("mimetype")) {
                String mime = new String(zip.readNBytes(64), java.nio.charset.StandardCharsets.US_ASCII).trim();
                if (mime.equals("application/epub+zip")) return ArchivoTipo.EPUB;
            }
        } catch (IOException e) {
            // no es un ZIP válido
        }
        throw ApiException.badRequest("El archivo debe ser un PDF o un EPUB válido");
    }

    private static String nombreLimpio(String original, Libro libro, ArchivoTipo tipo) {
        if (original == null || original.isBlank()) return nombreDescarga(libro, tipo);
        String base = Path.of(original).getFileName().toString().replaceAll("[\\\\/:*?\"<>|]", "_");
        return base.length() > 200 ? base.substring(0, 200) : base;
    }

    static String nombreDescarga(Libro libro, ArchivoTipo tipo) {
        String base = java.text.Normalizer.normalize(libro.getTitulo(), java.text.Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "")
                .replaceAll("[^A-Za-z0-9]+", "-")
                .replaceAll("(^-|-$)", "");
        if (base.isEmpty()) base = "libro-" + libro.getId();
        return base + "." + tipo.name().toLowerCase(Locale.ROOT);
    }

    /** PDF de muestra con portada y datos del libro (para libros digitales sin archivo subido). */
    static byte[] pdfDeMuestra(Libro libro) {
        try (PDDocument doc = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            PDType1Font serif = new PDType1Font(Standard14Fonts.FontName.TIMES_BOLD);
            PDType1Font texto = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
            PDType1Font negrita = new PDType1Font(Standard14Fonts.FontName.HELVETICA_BOLD);

            PDPage portada = new PDPage(PDRectangle.A5);
            doc.addPage(portada);
            float w = portada.getMediaBox().getWidth();
            float h = portada.getMediaBox().getHeight();
            try (PDPageContentStream cs = new PDPageContentStream(doc, portada)) {
                cs.setNonStrokingColor(0x50 / 255f, 0x25 / 255f, 0x83 / 255f);
                cs.addRect(0, 0, w, h);
                cs.fill();
                cs.setNonStrokingColor(1f, 1f, 1f);
                float y = h * 0.62f;
                for (String linea : partir(libro.getTitulo(), serif, 26, w - 60)) {
                    centrado(cs, serif, 26, linea, w, y);
                    y -= 32;
                }
                centrado(cs, texto, 13, seguro(libro.getAutor(), texto), w, y - 10);
                centrado(cs, negrita, 10, "Punto&Coma · Librería & Biblioteca", w, 40);
            }

            PDPage info = new PDPage(PDRectangle.A5);
            doc.addPage(info);
            try (PDPageContentStream cs = new PDPageContentStream(doc, info)) {
                float y = h - 60;
                y = parrafo(cs, serif, 18, libro.getTitulo(), 40, y, w - 80);
                y = parrafo(cs, texto, 11, "Autor: " + libro.getAutor() + "   ·   Género: " + libro.getGenero(), 40, y - 6, w - 80);
                if (libro.getDescripcion() != null) {
                    y = parrafo(cs, texto, 11, libro.getDescripcion(), 40, y - 14, w - 80);
                }
                parrafo(cs, negrita, 10, "Edición de muestra generada por Punto&Coma porque el vendedor aún no ha subido "
                        + "el archivo original de este libro. Tu compra queda registrada y podrás descargar la versión "
                        + "completa cuando esté disponible.", 40, y - 24, w - 80);
            }
            doc.save(out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static void centrado(PDPageContentStream cs, PDType1Font f, float size, String texto, float ancho, float y) throws IOException {
        float tw = f.getStringWidth(texto) / 1000 * size;
        cs.beginText();
        cs.setFont(f, size);
        cs.newLineAtOffset((ancho - tw) / 2, y);
        cs.showText(texto);
        cs.endText();
    }

    private static float parrafo(PDPageContentStream cs, PDType1Font f, float size, String texto, float x, float y, float ancho) throws IOException {
        for (String linea : partir(texto, f, size, ancho)) {
            cs.beginText();
            cs.setFont(f, size);
            cs.newLineAtOffset(x, y);
            cs.showText(linea);
            cs.endText();
            y -= size * 1.45f;
        }
        return y;
    }

    /** Parte el texto en líneas que caben en {@code ancho}, quitando caracteres que la fuente no soporta. */
    private static List<String> partir(String texto, PDType1Font f, float size, float ancho) throws IOException {
        List<String> lineas = new ArrayList<>();
        StringBuilder actual = new StringBuilder();
        for (String palabra : seguro(texto, f).split("\\s+")) {
            String prueba = actual.isEmpty() ? palabra : actual + " " + palabra;
            if (f.getStringWidth(prueba) / 1000 * size > ancho && !actual.isEmpty()) {
                lineas.add(actual.toString());
                actual = new StringBuilder(palabra);
            } else {
                actual = new StringBuilder(prueba);
            }
        }
        if (!actual.isEmpty()) lineas.add(actual.toString());
        return lineas;
    }

    /** Las fuentes estándar usan WinAnsi: se reemplazan los caracteres que no puede dibujar. */
    private static String seguro(String texto, PDType1Font f) {
        StringBuilder sb = new StringBuilder();
        texto.codePoints().forEach(cp -> {
            String c = new String(Character.toChars(cp));
            try {
                f.encode(c);
                sb.append(c);
            } catch (IOException | IllegalArgumentException e) {
                sb.append('?');
            }
        });
        return sb.toString().replace('\n', ' ');
    }
}
