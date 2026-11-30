package com.puntocoma.back.lector;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Convierte un EPUB en capítulos de texto (lista de párrafos) siguiendo el "spine" del OPF.
 * No ejecuta ni descarga nada: el XML se lee sin DTD ni entidades externas.
 */
public final class EpubParser {

    public record Capitulo(String titulo, List<String> parrafos) {}

    private static final Pattern QUITAR = Pattern.compile("(?is)<(script|style|head)[^>]*>.*?</\\1>");
    private static final Pattern BLOQUE = Pattern.compile("(?i)</?(p|div|h[1-6]|li|blockquote|section|article|tr|br|pre)\\b[^>]*>");
    private static final Pattern TITULO = Pattern.compile("(?is)<h[1-3][^>]*>(.*?)</h[1-3]>");
    private static final Pattern ETIQUETA = Pattern.compile("(?s)<[^>]+>");
    private static final Pattern ENTIDAD_NUM = Pattern.compile("&#(x?)([0-9a-fA-F]+);");
    private static final Map<String, String> ENTIDADES = Map.ofEntries(
            Map.entry("&nbsp;", " "), Map.entry("&amp;", "&"), Map.entry("&lt;", "<"), Map.entry("&gt;", ">"),
            Map.entry("&quot;", "\""), Map.entry("&apos;", "'"), Map.entry("&mdash;", "—"), Map.entry("&ndash;", "–"),
            Map.entry("&hellip;", "…"), Map.entry("&laquo;", "«"), Map.entry("&raquo;", "»"), Map.entry("&iexcl;", "¡"),
            Map.entry("&iquest;", "¿"), Map.entry("&ldquo;", "“"), Map.entry("&rdquo;", "”"), Map.entry("&lsquo;", "‘"),
            Map.entry("&rsquo;", "’"));

    private EpubParser() {}

    public static List<Capitulo> leer(byte[] epub) throws IOException {
        Map<String, byte[]> archivos = descomprimir(epub);
        String opfRuta = rutaOpf(archivos);
        Document opf = xml(archivos.get(opfRuta));
        String base = opfRuta.contains("/") ? opfRuta.substring(0, opfRuta.lastIndexOf('/') + 1) : "";

        Map<String, String> manifest = new HashMap<>();
        NodeList items = opf.getElementsByTagNameNS("*", "item");
        for (int i = 0; i < items.getLength(); i++) {
            Element it = (Element) items.item(i);
            manifest.put(it.getAttribute("id"), it.getAttribute("href"));
        }
        List<Capitulo> capitulos = new ArrayList<>();
        NodeList spine = opf.getElementsByTagNameNS("*", "itemref");
        for (int i = 0; i < spine.getLength(); i++) {
            Element ref = (Element) spine.item(i);
            if ("no".equalsIgnoreCase(ref.getAttribute("linear"))) continue;
            String href = manifest.get(ref.getAttribute("idref"));
            if (href == null) continue;
            byte[] contenido = archivos.get(normalizar(base + URLDecoder.decode(href.split("#")[0], StandardCharsets.UTF_8)));
            if (contenido == null) continue;
            String html = new String(contenido, StandardCharsets.UTF_8);
            List<String> parrafos = parrafos(html);
            if (parrafos.isEmpty()) continue;
            Matcher t = TITULO.matcher(html);
            String titulo = t.find() ? limpiar(t.group(1)) : null;
            if (titulo == null || titulo.isBlank()) titulo = "Capítulo " + (capitulos.size() + 1);
            capitulos.add(new Capitulo(titulo, parrafos));
        }
        if (capitulos.isEmpty()) throw new IOException("El EPUB no tiene contenido legible");
        return capitulos;
    }

    static List<String> parrafos(String html) {
        String cuerpo = QUITAR.matcher(html).replaceAll(" ");
        cuerpo = BLOQUE.matcher(cuerpo).replaceAll("\n");
        List<String> salida = new ArrayList<>();
        for (String linea : cuerpo.split("\n")) {
            String texto = limpiar(linea);
            if (!texto.isBlank()) salida.add(texto);
        }
        return salida;
    }

    static String limpiar(String fragmento) {
        String t = ETIQUETA.matcher(fragmento).replaceAll("");
        for (var e : ENTIDADES.entrySet()) t = t.replace(e.getKey(), e.getValue());
        Matcher m = ENTIDAD_NUM.matcher(t);
        StringBuilder sb = new StringBuilder();
        while (m.find()) {
            int cp;
            try {
                cp = Integer.parseInt(m.group(2), m.group(1).isEmpty() ? 10 : 16);
            } catch (NumberFormatException e) {
                cp = '?';
            }
            m.appendReplacement(sb, Matcher.quoteReplacement(Character.isValidCodePoint(cp) ? new String(Character.toChars(cp)) : "?"));
        }
        m.appendTail(sb);
        return sb.toString().replaceAll("\\s+", " ").trim();
    }

    private static Map<String, byte[]> descomprimir(byte[] epub) throws IOException {
        Map<String, byte[]> archivos = new HashMap<>();
        long total = 0;
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(epub))) {
            ZipEntry e;
            while ((e = zip.getNextEntry()) != null) {
                if (e.isDirectory()) continue;
                byte[] datos = zip.readNBytes(50 * 1024 * 1024);
                total += datos.length;
                if (total > 200L * 1024 * 1024) throw new IOException("EPUB demasiado grande al descomprimir");
                archivos.put(normalizar(e.getName()), datos);
            }
        }
        if (archivos.isEmpty()) throw new IOException("El archivo no es un EPUB válido");
        return archivos;
    }

    private static String rutaOpf(Map<String, byte[]> archivos) throws IOException {
        byte[] container = archivos.get("META-INF/container.xml");
        if (container != null) {
            NodeList roots = xml(container).getElementsByTagNameNS("*", "rootfile");
            if (roots.getLength() > 0) {
                String ruta = normalizar(((Element) roots.item(0)).getAttribute("full-path"));
                if (archivos.containsKey(ruta)) return ruta;
            }
        }
        return archivos.keySet().stream().filter(k -> k.endsWith(".opf")).findFirst()
                .orElseThrow(() -> new IOException("El EPUB no tiene archivo OPF"));
    }

    private static String normalizar(String ruta) {
        Deque<String> partes = new ArrayDeque<>();
        for (String p : ruta.replace('\\', '/').split("/")) {
            if (p.isEmpty() || p.equals(".")) continue;
            if (p.equals("..")) { if (!partes.isEmpty()) partes.removeLast(); }
            else partes.addLast(p);
        }
        return String.join("/", partes);
    }

    private static Document xml(byte[] datos) throws IOException {
        if (datos == null) throw new IOException("Falta un archivo dentro del EPUB");
        try {
            DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
            f.setNamespaceAware(true);
            f.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            f.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            f.setExpandEntityReferences(false);
            DocumentBuilder b = f.newDocumentBuilder();
            return b.parse(new ByteArrayInputStream(datos));
        } catch (Exception e) {
            throw new IOException("XML inválido dentro del EPUB", e);
        }
    }
}
