package com.puntocoma.back.api;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.mock.web.MockMultipartFile;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Sprint 4: HU-09 visualizador, HU-10 ventas y panel, HU-11 inventario, HU-12 reportes PDF (CA-04, CA-05). */
@SpringBootTest
@AutoConfigureMockMvc
class Sprint4LectorPanelReportesTest extends ApiTestSupport {

    static final String PAGO = """
            {%s"pago":{"titular":"Lectora","numero":"4242424242424242","vencimiento":"12/30","cvv":"123"}}
            """;

    long comprar(String token, long libroId, String modalidad) throws Exception {
        postJson("/api/carrito/items", token, "{\"libroId\":" + libroId + "}").andExpect(status().isCreated());
        String body = postJson("/api/compras/checkout", token, PAGO.formatted(modalidad == null ? "" : "\"modalidadEntrega\":\"" + modalidad + "\","))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return ((Number) JsonPath.read(body, "$.id")).longValue();
    }

    void subir(String token, long libroId, byte[] contenido, String nombre) throws Exception {
        mvc.perform(multipart("/api/libros/" + libroId + "/archivo")
                        .file(new MockMultipartFile("archivo", nombre, "application/octet-stream", contenido))
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk());
    }

    @Test
    void lectorAbreLaEdicionDeMuestraEnPdfYGuardaLaPosicion() throws Exception {
        String vendedor = nuevoUsuario();
        String lector = nuevoUsuario();
        long libro = publicar(vendedor, libroJson("Para leer", "Autora", "Novela", "DIGITAL", "VENTA", "10.00", 5));

        get("/api/lector/" + libro, lector).andExpect(status().isForbidden());
        comprar(lector, libro, null);

        get("/api/lector/" + libro, lector).andExpect(status().isOk())
                .andExpect(jsonPath("$.tipo").value("PDF"))
                .andExpect(jsonPath("$.muestra").value(true))
                .andExpect(jsonPath("$.totalPaginas").value(2))
                .andExpect(jsonPath("$.pagina").value(1));
        get("/api/lector/" + libro + "/paginas/1", lector).andExpect(status().isOk())
                .andExpect(jsonPath("$.imagen", startsWith("data:image/jpeg;base64,")))
                .andExpect(jsonPath("$.ancho", greaterThan(100)))
                .andExpect(jsonPath("$.total").value(2));
        get("/api/lector/" + libro + "/paginas/3", lector).andExpect(status().isBadRequest());

        putJson("/api/lector/" + libro + "/progreso", lector, "{\"pagina\":2}").andExpect(status().isOk())
                .andExpect(jsonPath("$.porcentaje").value(100));
        get("/api/lector/" + libro, lector).andExpect(jsonPath("$.pagina").value(2)).andExpect(jsonPath("$.porcentaje").value(100));
        get("/api/lector/progreso", lector).andExpect(jsonPath("$[0].libroId").value(libro));
        // El dueño puede leer su propio libro
        get("/api/lector/" + libro, vendedor).andExpect(status().isOk());
    }

    @Test
    void lectorDivideUnEpubEnCapitulosYPaginas() throws Exception {
        String vendedor = nuevoUsuario();
        String lector = nuevoUsuario();
        long libro = publicar(vendedor, libroJson("Novela EPUB", "Autor", "Novela", "DIGITAL", "VENTA", "20.00", 5));
        long fisico = publicar(vendedor, libroJson("Papel", "Autor", "Novela", "FISICO", "VENTA", "20.00", 5));
        subir(vendedor, libro, epub(), "novela.epub");
        comprar(lector, libro, null);

        String info = get("/api/lector/" + libro, lector).andExpect(status().isOk())
                .andExpect(jsonPath("$.tipo").value("EPUB"))
                .andExpect(jsonPath("$.muestra").value(false))
                .andExpect(jsonPath("$.capitulos", hasSize(2)))
                .andExpect(jsonPath("$.capitulos[0].titulo").value("Capítulo uno: El comienzo"))
                .andExpect(jsonPath("$.capitulos[0].pagina").value(1))
                .andReturn().getResponse().getContentAsString();
        int total = JsonPath.read(info, "$.totalPaginas");
        int capDos = JsonPath.read(info, "$.capitulos[1].pagina");
        assertThat(total).isGreaterThan(2);
        assertThat(capDos).isGreaterThan(1);

        get("/api/lector/" + libro + "/paginas/1", lector)
                .andExpect(jsonPath("$.encabezado").value("Capítulo uno: El comienzo"))
                .andExpect(jsonPath("$.parrafos[0]").value("Érase una vez «una librería» & un lector."))
                .andExpect(jsonPath("$.capitulo").value(1))
                .andExpect(jsonPath("$.totalCapitulos").value(2))
                .andExpect(jsonPath("$.imagen").doesNotExist());
        get("/api/lector/" + libro + "/paginas/" + capDos, lector)
                .andExpect(jsonPath("$.encabezado").value("Capítulo dos"))
                .andExpect(jsonPath("$.capitulo").value(2));
        get("/api/lector/" + fisico, vendedor).andExpect(status().isBadRequest());
    }

    @Test
    void archivoDanadoMuestraMensajeDeError() throws Exception {
        String vendedor = nuevoUsuario();
        long libro = publicar(vendedor, libroJson("Dañado", "X", "G", "DIGITAL", "VENTA", "5.00", 5));
        // Pasa la validación de subida (ZIP con mimetype EPUB) pero no tiene contenido
        subir(vendedor, libro, zip(new String[][]{{"mimetype", "application/epub+zip"}}), "roto.epub");
        get("/api/lector/" + libro, vendedor).andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.mensaje", containsString("dañado")));
    }

    @Test
    void vendedorGestionaVentasYEstadoDeEntrega() throws Exception {
        String vendedor = nuevoUsuario();
        String comprador = nuevoUsuario();
        long fisico = publicar(vendedor, libroJson("Para enviar", "X", "G", "FISICO", "VENTA", "50.00", 5));
        long digital = publicar(vendedor, libroJson("Para descargar", "X", "G", "DIGITAL", "VENTA", "15.00", 5));
        long compraFisica = comprar(comprador, fisico, "ENVIO");
        long compraDigital = comprar(comprador, digital, null);
        String admin = tokenAdmin();

        get("/api/ventas", comprador).andExpect(status().isForbidden());
        get("/api/ventas", admin).andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.id == " + compraFisica + ")].estadoEntrega", contains("PENDIENTE")))
                .andExpect(jsonPath("$[?(@.id == " + compraFisica + ")].comprador.nombre", contains("Usuario Prueba")))
                .andExpect(jsonPath("$[?(@.id == " + compraDigital + ")].estadoEntrega", contains("ENTREGADA")));
        get("/api/ventas?estado=PENDIENTE&formato=FISICO", admin)
                .andExpect(jsonPath("$[*].id", hasItem((int) compraFisica)))
                .andExpect(jsonPath("$[*].id", not(hasItem((int) compraDigital))));

        putJson("/api/ventas/" + compraFisica + "/entrega", admin, "{\"estado\":\"LISTA_RETIRO\"}").andExpect(status().isConflict());
        putJson("/api/ventas/" + compraFisica + "/entrega", admin, "{\"estado\":\"ENVIADA\"}").andExpect(status().isOk())
                .andExpect(jsonPath("$.estadoEntrega").value("ENVIADA"));
        putJson("/api/ventas/" + compraFisica + "/entrega", admin, "{\"estado\":\"ENTREGADA\"}").andExpect(status().isOk());
        putJson("/api/ventas/" + compraFisica + "/entrega", admin, "{\"estado\":\"ENVIADA\"}").andExpect(status().isConflict());
        putJson("/api/ventas/" + compraDigital + "/entrega", admin, "{\"estado\":\"ENTREGADA\"}").andExpect(status().isBadRequest());
        // El comprador ve el estado actualizado
        get("/api/compras/" + compraFisica, comprador).andExpect(jsonPath("$.estadoEntrega").value("ENTREGADA"));
    }

    @Test
    void panelResumeVentasPrestamosYCatalogo() throws Exception {
        String vendedor = nuevoUsuario();
        String comprador = nuevoUsuario();
        long libro = publicar(vendedor, libroJson("Panel", "X", "G", "FISICO", "AMBOS", "100.00", 3));
        comprar(comprador, libro, "RETIRO");
        String admin = tokenAdmin();

        get("/api/panel/resumen", comprador).andExpect(status().isForbidden());
        get("/api/panel/resumen?periodo=SEMANA", admin).andExpect(status().isBadRequest());
        get("/api/panel/resumen", admin).andExpect(status().isOk())
                .andExpect(jsonPath("$.ventas.total", greaterThanOrEqualTo(100.0)))
                .andExpect(jsonPath("$.ventas.fisico", greaterThanOrEqualTo(100.0)))
                .andExpect(jsonPath("$.ventas.pendientesEntrega", greaterThanOrEqualTo(1)))
                .andExpect(jsonPath("$.diario", hasSize(7)))
                .andExpect(jsonPath("$.semanal", hasSize(4)))
                .andExpect(jsonPath("$.catalogo.titulos", greaterThan(0)))
                .andExpect(jsonPath("$.movimientos[0].tipo").exists())
                .andExpect(jsonPath("$.periodo.etiqueta").exists());
        get("/api/panel/resumen?periodo=ANIO", admin).andExpect(status().isOk());
        get("/api/panel/resumen?desde=2026-01-01&hasta=2025-01-01", admin).andExpect(status().isBadRequest());
    }

    @Test
    void ajusteDeStockDesdeInventario() throws Exception {
        String dueno = nuevoUsuario();
        long libro = publicar(dueno, libroJson("Stock", "X", "G", "FISICO", "VENTA", "10.00", 5));
        patch("/api/libros/" + libro + "/stock", nuevoUsuario(), "{\"stock\":9}").andExpect(status().isForbidden());
        patch("/api/libros/" + libro + "/stock", dueno, "{\"stock\":0}").andExpect(status().isOk())
                .andExpect(jsonPath("$.stock").value(0)).andExpect(jsonPath("$.estado").value("AGOTADO"));
        patch("/api/libros/" + libro + "/stock", tokenAdmin(), "{\"stock\":12}").andExpect(status().isOk())
                .andExpect(jsonPath("$.estado").value("DISPONIBLE"));
        patch("/api/libros/" + libro + "/stock", dueno, "{\"stock\":-1}").andExpect(status().isBadRequest());
    }

    @Test
    void reportesPdfDeVentasPrestamosUsuariosInventarioYConsolidado() throws Exception {
        String admin = tokenAdmin();
        for (String tipo : new String[]{"ventas", "prestamos", "usuarios", "inventario", "general"}) {
            byte[] pdf = mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/reportes/" + tipo)
                            .param("periodo", "ANIO").header("Authorization", "Bearer " + admin))
                    .andExpect(status().isOk())
                    .andExpect(content().contentType("application/pdf"))
                    .andExpect(header().string("Content-Disposition", containsString("reporte-" + tipo)))
                    .andReturn().getResponse().getContentAsByteArray();
            assertThat(new String(pdf, 0, 5, StandardCharsets.US_ASCII)).as(tipo).isEqualTo("%PDF-");
        }
        get("/api/reportes/ventas", nuevoUsuario()).andExpect(status().isForbidden());
        get("/api/reportes/finanzas", admin).andExpect(status().isBadRequest());

        String enlace = postJson("/api/reportes/enlace", admin, "{\"tipo\":\"VENTAS\",\"desde\":\"2026-01-01\",\"hasta\":\"2026-12-31\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.nombreArchivo").value("reporte-ventas-2026-01-01_2026-12-31.pdf"))
                .andReturn().getResponse().getContentAsString();
        String url = JsonPath.read(enlace, "$.url");
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/reportes/archivo")
                        .param("token", url.substring(url.indexOf("token=") + 6)))
                .andExpect(status().isOk()).andExpect(content().contentType("application/pdf"));
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/reportes/archivo").param("token", "x"))
                .andExpect(status().isUnauthorized());
        postJson("/api/reportes/enlace", nuevoUsuario(), "{\"tipo\":\"VENTAS\"}").andExpect(status().isForbidden());
    }

    org.springframework.test.web.servlet.ResultActions patch(String url, String token, String json) throws Exception {
        return mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch(url)
                .header("Authorization", "Bearer " + token).contentType("application/json").content(json));
    }

    /** EPUB mínimo con 2 capítulos; el primero es largo para que ocupe varias páginas. */
    static byte[] epub() throws Exception {
        StringBuilder largo = new StringBuilder();
        for (int i = 0; i < 12; i++) {
            largo.append("<p>Párrafo ").append(i + 1).append(". ")
                    .append("La lectura es un viaje que se recorre página a página, sin prisa y con atención. ".repeat(4))
                    .append("</p>");
        }
        String cap1 = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><html xmlns=\"http://www.w3.org/1999/xhtml\"><head><title>x</title>"
                + "<style>p{color:red}</style></head><body><h1>Capítulo uno: El comienzo</h1>"
                + "<p>&#201;rase una vez &laquo;una librer&iacute;a&raquo; &amp; un lector.</p>" + largo + "</body></html>";
        String cap2 = "<html xmlns=\"http://www.w3.org/1999/xhtml\"><body><h2>Capítulo dos</h2><p>Fin de la historia.</p></body></html>";
        String opf = "<?xml version=\"1.0\"?><package xmlns=\"http://www.idpf.org/2007/opf\" version=\"3.0\"><metadata/>"
                + "<manifest><item id=\"c1\" href=\"texto/cap1.xhtml\" media-type=\"application/xhtml+xml\"/>"
                + "<item id=\"c2\" href=\"texto/cap2.xhtml\" media-type=\"application/xhtml+xml\"/></manifest>"
                + "<spine><itemref idref=\"c1\"/><itemref idref=\"c2\"/></spine></package>";
        String container = "<?xml version=\"1.0\"?><container version=\"1.0\" xmlns=\"urn:oasis:names:tc:opendocument:xmlns:container\">"
                + "<rootfiles><rootfile full-path=\"OEBPS/content.opf\" media-type=\"application/oebps-package+xml\"/></rootfiles></container>";
        return zip(new String[][]{{"mimetype", "application/epub+zip"}, {"META-INF/container.xml", container},
                {"OEBPS/content.opf", opf}, {"OEBPS/texto/cap1.xhtml", cap1.replace("&iacute;", "í")}, {"OEBPS/texto/cap2.xhtml", cap2}});
    }

    static byte[] zip(String[][] archivos) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipOutputStream z = new ZipOutputStream(out)) {
            for (String[] a : archivos) {
                z.putNextEntry(new ZipEntry(a[0]));
                z.write(a[1].getBytes(StandardCharsets.UTF_8));
                z.closeEntry();
            }
        }
        return out.toByteArray();
    }
}
