package com.puntocoma.back.reportes;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;

import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * Pequeño "maquetador" de reportes en PDF (A4): encabezado con marca, tarjetas de totales,
 * títulos de sección y tablas que continúan en páginas nuevas. Pie con "Página x de y".
 */
public class PdfDocumento implements AutoCloseable {

    static final Color MORADO = new Color(0x50, 0x25, 0x83);
    static final Color LILA = new Color(0xF4, 0xEE, 0xFF);
    static final Color GRIS = new Color(0x6B, 0x64, 0x78);
    static final Color TEXTO = new Color(0x1E, 0x1B, 0x2E);
    static final Color LINEA = new Color(0xE4, 0xD9, 0xF5);

    private static final float MARGEN = 40;
    private final PDDocument doc = new PDDocument();
    private final PDType1Font normal = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
    private final PDType1Font negrita = new PDType1Font(Standard14Fonts.FontName.HELVETICA_BOLD);
    private final PDType1Font serif = new PDType1Font(Standard14Fonts.FontName.TIMES_BOLD);
    private final String pie;
    private PDPageContentStream cs;
    private float y;
    private final float ancho = PDRectangle.A4.getWidth();
    private final float alto = PDRectangle.A4.getHeight();

    public record Columna(String titulo, float ancho, boolean derecha) {
        public static Columna izq(String t, float a) { return new Columna(t, a, false); }
        public static Columna der(String t, float a) { return new Columna(t, a, true); }
    }

    public PdfDocumento(String titulo, String subtitulo, String pie) throws IOException {
        this.pie = pie;
        nuevaPagina();
        // Encabezado de marca
        cs.setNonStrokingColor(MORADO);
        cs.addRect(0, alto - 90, ancho, 90);
        cs.fill();
        texto(serif, 22, Color.WHITE, MARGEN, alto - 45, "Punto&Coma");
        texto(normal, 9, new Color(0xE9, 0xDD, 0xFF), MARGEN, alto - 60, "LIBRERÍA & BIBLIOTECA");
        float tw = ancho(negrita, 14, titulo);
        texto(negrita, 14, Color.WHITE, ancho - MARGEN - tw, alto - 45, titulo);
        float sw = ancho(normal, 9, subtitulo);
        texto(normal, 9, new Color(0xE9, 0xDD, 0xFF), ancho - MARGEN - sw, alto - 60, subtitulo);
        y = alto - 120;
    }

    /** Fila de tarjetas con un valor grande y su etiqueta. */
    public void tarjetas(List<String[]> valores) throws IOException {
        float gap = 10;
        float w = (ancho - 2 * MARGEN - gap * (valores.size() - 1)) / valores.size();
        espacio(62);
        float x = MARGEN;
        for (String[] v : valores) {
            cs.setNonStrokingColor(LILA);
            cs.addRect(x, y - 52, w, 52);
            cs.fill();
            texto(negrita, 15, MORADO, x + 10, y - 24, recortar(negrita, 15, v[0], w - 20));
            texto(normal, 8, GRIS, x + 10, y - 40, recortar(normal, 8, v[1], w - 20));
            x += w + gap;
        }
        y -= 66;
    }

    public void seccion(String titulo) throws IOException {
        espacio(120); // que el título no quede solo al final de la página
        y -= 8;
        texto(serif, 14, TEXTO, MARGEN, y, titulo);
        y -= 16;
    }

    public void parrafo(String texto) throws IOException {
        for (String linea : partir(normal, 9.5f, texto, ancho - 2 * MARGEN)) {
            espacio(14);
            texto(normal, 9.5f, GRIS, MARGEN, y, linea);
            y -= 13;
        }
    }

    /** Tabla; las filas que no caben pasan a la siguiente página repitiendo el encabezado. */
    public void tabla(List<Columna> columnas, List<String[]> filas) throws IOException {
        float total = columnas.stream().map(Columna::ancho).reduce(0f, Float::sum);
        float escala = (ancho - 2 * MARGEN) / total;
        encabezadoTabla(columnas, escala);
        if (filas.isEmpty()) {
            espacio(18);
            texto(normal, 9, GRIS, MARGEN + 6, y - 12, "Sin registros en este periodo.");
            y -= 20;
            return;
        }
        boolean alterna = false;
        for (String[] fila : filas) {
            if (y - 18 < MARGEN + 30) {
                nuevaPagina();
                encabezadoTabla(columnas, escala);
            }
            if (alterna) {
                cs.setNonStrokingColor(new Color(0xFB, 0xF9, 0xFF));
                cs.addRect(MARGEN, y - 16, ancho - 2 * MARGEN, 16);
                cs.fill();
            }
            alterna = !alterna;
            float x = MARGEN;
            for (int i = 0; i < columnas.size(); i++) {
                Columna c = columnas.get(i);
                float w = c.ancho() * escala;
                String v = recortar(normal, 8.5f, fila[i] == null ? "" : fila[i], w - 8);
                float tx = c.derecha() ? x + w - 4 - ancho(normal, 8.5f, v) : x + 4;
                texto(normal, 8.5f, TEXTO, tx, y - 11.5f, v);
                x += w;
            }
            y -= 16;
        }
        cs.setStrokingColor(LINEA);
        cs.setLineWidth(0.6f);
        cs.moveTo(MARGEN, y);
        cs.lineTo(ancho - MARGEN, y);
        cs.stroke();
        y -= 6;
    }

    /** Fila de total alineada a la derecha debajo de una tabla. */
    public void total(String etiqueta, String valor) throws IOException {
        espacio(20);
        String t = etiqueta + "  " + valor;
        texto(negrita, 10.5f, MORADO, ancho - MARGEN - ancho(negrita, 10.5f, t), y - 12, t);
        y -= 22;
    }

    public byte[] terminar() throws IOException {
        cs.close();
        cs = null;
        int n = doc.getNumberOfPages();
        for (int i = 0; i < n; i++) {
            PDPage p = doc.getPage(i);
            try (PDPageContentStream c = new PDPageContentStream(doc, p, PDPageContentStream.AppendMode.APPEND, true)) {
                String izquierda = seguro(pie);
                String derecha = "Página " + (i + 1) + " de " + n;
                c.setNonStrokingColor(GRIS);
                c.beginText();
                c.setFont(normal, 8);
                c.newLineAtOffset(MARGEN, 22);
                c.showText(izquierda);
                c.endText();
                c.beginText();
                c.setFont(normal, 8);
                c.newLineAtOffset(ancho - MARGEN - ancho(normal, 8, derecha), 22);
                c.showText(derecha);
                c.endText();
            }
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        doc.save(out);
        return out.toByteArray();
    }

    @Override
    public void close() throws IOException {
        if (cs != null) cs.close();
        doc.close();
    }

    private void encabezadoTabla(List<Columna> columnas, float escala) throws IOException {
        espacio(40);
        cs.setNonStrokingColor(MORADO);
        cs.addRect(MARGEN, y - 18, ancho - 2 * MARGEN, 18);
        cs.fill();
        float x = MARGEN;
        for (Columna c : columnas) {
            float w = c.ancho() * escala;
            String t = recortar(negrita, 8.5f, c.titulo(), w - 8);
            float tx = c.derecha() ? x + w - 4 - ancho(negrita, 8.5f, t) : x + 4;
            texto(negrita, 8.5f, Color.WHITE, tx, y - 12.5f, t);
            x += w;
        }
        y -= 20;
    }

    private void espacio(float necesario) throws IOException {
        if (y - necesario < MARGEN + 30) nuevaPagina();
    }

    private void nuevaPagina() throws IOException {
        if (cs != null) cs.close();
        PDPage p = new PDPage(PDRectangle.A4);
        doc.addPage(p);
        cs = new PDPageContentStream(doc, p);
        y = alto - MARGEN;
    }

    private void texto(PDType1Font f, float size, Color color, float x, float yy, String t) throws IOException {
        cs.setNonStrokingColor(color);
        cs.beginText();
        cs.setFont(f, size);
        cs.newLineAtOffset(x, yy);
        cs.showText(seguro(t));
        cs.endText();
    }

    private float ancho(PDType1Font f, float size, String t) throws IOException {
        return f.getStringWidth(seguro(t)) / 1000 * size;
    }

    private String recortar(PDType1Font f, float size, String t, float max) throws IOException {
        String s = seguro(t);
        if (ancho(f, size, s) <= max) return s;
        while (s.length() > 1 && ancho(f, size, s + "…") > max) s = s.substring(0, s.length() - 1);
        return s + "…";
    }

    private List<String> partir(PDType1Font f, float size, String texto, float max) throws IOException {
        List<String> lineas = new ArrayList<>();
        StringBuilder actual = new StringBuilder();
        for (String palabra : seguro(texto).split("\\s+")) {
            String prueba = actual.isEmpty() ? palabra : actual + " " + palabra;
            if (ancho(f, size, prueba) > max && !actual.isEmpty()) {
                lineas.add(actual.toString());
                actual = new StringBuilder(palabra);
            } else {
                actual = new StringBuilder(prueba);
            }
        }
        if (!actual.isEmpty()) lineas.add(actual.toString());
        return lineas;
    }

    /** Las fuentes estándar usan WinAnsi: los caracteres que no pueden dibujar se cambian por "?". */
    private static final PDType1Font WINANSI = new PDType1Font(Standard14Fonts.FontName.HELVETICA);

    static String seguro(String texto) {
        if (texto == null) return "";
        PDType1Font f = WINANSI;
        StringBuilder sb = new StringBuilder();
        texto.replace('\n', ' ').replace('\t', ' ').codePoints().forEach(cp -> {
            String c = new String(Character.toChars(cp));
            try {
                f.encode(c);
                sb.append(c);
            } catch (IOException | IllegalArgumentException e) {
                sb.append('?');
            }
        });
        return sb.toString();
    }
}
