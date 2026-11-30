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

/** Sprint 3: HU-06 carrito, HU-07 checkout simulado (CA-09), HU-08 descargas (CA-03), HU-13 historial. */
@SpringBootTest
@AutoConfigureMockMvc
class Sprint3ComprasDescargasTest extends ApiTestSupport {

    static final String APROBADA = "4242 4242 4242 4242";
    static final String RECHAZADA = "4000 0000 0000 0002";

    static String pago(String numero, String modalidad) {
        return """
                {%s"pago":{"titular":"Lectora Prueba","numero":"%s","vencimiento":"12/30","cvv":"123"}}
                """.formatted(modalidad == null ? "" : "\"modalidadEntrega\":\"" + modalidad + "\",", numero);
    }

    long agregar(String token, long libroId, int cantidad) throws Exception {
        String body = postJson("/api/carrito/items", token, "{\"libroId\":%d,\"cantidad\":%d}".formatted(libroId, cantidad))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        java.util.List<Integer> ids = JsonPath.read(body, "$.items[?(@.libro.id == " + libroId + ")].id");
        return ids.get(0);
    }

    @Test
    void carritoSumaCambiaCantidadYQuita() throws Exception {
        String vendedor = nuevoUsuario();
        String lector = nuevoUsuario();
        long a = publicar(vendedor, libroJson("Libro A", "X", "Novela", "FISICO", "VENTA", "100.00", 5));
        long b = publicar(vendedor, libroJson("Libro B", "X", "Novela", "DIGITAL", "AMBOS", "50.50", 10));

        long itemA = agregar(lector, a, 2);
        agregar(lector, b, 1);
        get("/api/carrito", lector).andExpect(status().isOk())
                .andExpect(jsonPath("$.items", hasSize(2)))
                .andExpect(jsonPath("$.articulos").value(3))
                .andExpect(jsonPath("$.subtotal").value(250.50))
                .andExpect(jsonPath("$.envio").value(0))
                .andExpect(jsonPath("$.total").value(250.50))
                .andExpect(jsonPath("$.requiereEntrega").value(true))
                .andExpect(jsonPath("$.listoParaPagar").value(true));

        // Agregar el mismo libro físico suma la cantidad
        agregar(lector, a, 1);
        get("/api/carrito", lector).andExpect(jsonPath("$.articulos").value(4));
        putJson("/api/carrito/items/" + itemA, lector, "{\"cantidad\":1}").andExpect(jsonPath("$.articulos").value(2));
        putJson("/api/carrito/items/" + itemA, lector, "{\"cantidad\":6}").andExpect(status().isConflict());
        delete("/api/carrito/items/" + itemA, lector).andExpect(status().isOk()).andExpect(jsonPath("$.items", hasSize(1)))
                .andExpect(jsonPath("$.requiereEntrega").value(false));
        // Otro usuario no puede tocar mi carrito
        delete("/api/carrito/items/" + itemA, nuevoUsuario()).andExpect(status().isNotFound());
    }

    @Test
    void reglasParaAgregarAlCarrito() throws Exception {
        String vendedor = nuevoUsuario();
        String lector = nuevoUsuario();
        long soloPrestamo = publicar(vendedor, libroJson("Sólo préstamo", "X", "G", "FISICO", "PRESTAMO", null, 3));
        long fisico = publicar(vendedor, libroJson("Físico", "X", "G", "FISICO", "VENTA", "20.00", 2));
        long digital = publicar(vendedor, libroJson("Digital", "X", "G", "DIGITAL", "VENTA", "15.00", 50));

        postJson("/api/carrito/items", lector, "{\"libroId\":" + soloPrestamo + "}").andExpect(status().isBadRequest());
        postJson("/api/carrito/items", vendedor, "{\"libroId\":" + fisico + "}").andExpect(status().isBadRequest());
        postJson("/api/carrito/items", lector, "{\"libroId\":" + fisico + ",\"cantidad\":3}").andExpect(status().isConflict());
        postJson("/api/carrito/items", lector, "{\"libroId\":" + fisico + ",\"cantidad\":11}").andExpect(status().isBadRequest());
        postJson("/api/carrito/items", lector, "{\"libroId\":" + digital + ",\"cantidad\":3}").andExpect(status().isCreated())
                .andExpect(jsonPath("$.items[0].cantidad").value(1));
        postJson("/api/carrito/items", lector, "{\"libroId\":" + digital + "}").andExpect(status().isConflict());
    }

    @Test
    void checkoutValidaEntregaYTarjeta() throws Exception {
        String vendedor = nuevoUsuario();
        String lector = nuevoUsuario();
        long fisico = publicar(vendedor, libroJson("Para pagar", "X", "G", "FISICO", "VENTA", "80.00", 3));

        postJson("/api/compras/checkout", lector, pago(APROBADA, "ENVIO")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.mensaje").value("Tu carrito está vacío"));
        agregar(lector, fisico, 2);
        postJson("/api/compras/checkout", lector, pago(APROBADA, null)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.mensaje", containsString("Elige cómo recibir")));
        postJson("/api/compras/checkout", lector, pago("4242 4242 4242 4241", "ENVIO")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.mensaje").value("El número de tarjeta no es válido"));
        postJson("/api/compras/checkout", lector, pago(APROBADA, "ENVIO").replace("12/30", "01/20"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.mensaje").value("La tarjeta está vencida"));
        postJson("/api/compras/checkout", lector, pago(APROBADA, "ENVIO").replace("\"123\"", "\"12\""))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errores['pago.cvv']").exists());

        // CU-07 flujo alterno: pago rechazado -> mensaje, no se cobra ni cambia el stock ni el carrito
        postJson("/api/compras/checkout", lector, pago(RECHAZADA, "ENVIO")).andExpect(status().isPaymentRequired())
                .andExpect(jsonPath("$.mensaje", containsString("rechazado")));
        get("/api/libros/" + fisico, lector).andExpect(jsonPath("$.stock").value(3));
        get("/api/carrito", lector).andExpect(jsonPath("$.articulos").value(2));
    }

    @Test
    void checkoutExitosoRegistraCompraDescuentaStockYVaciaCarrito() throws Exception {
        String vendedor = nuevoUsuario();
        String lector = nuevoUsuario();
        long fisico = publicar(vendedor, libroJson("Comprado", "X", "G", "FISICO", "AMBOS", "120.00", 2));
        long digital = publicar(vendedor, libroJson("Ebook", "X", "G", "DIGITAL", "VENTA", "30.00", 5));
        agregar(lector, fisico, 2);
        agregar(lector, digital, 1);

        String body = postJson("/api/compras/checkout", lector, pago(APROBADA, "RETIRO"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.referencia", startsWith("TK-")))
                .andExpect(jsonPath("$.estado").value("PAGADA"))
                .andExpect(jsonPath("$.modalidadEntrega").value("RETIRO"))
                .andExpect(jsonPath("$.metodoPago").value("Visa •• 4242"))
                .andExpect(jsonPath("$.total").value(270.00))
                .andExpect(jsonPath("$.articulos").value(3))
                .andExpect(jsonPath("$.items[?(@.formato == 'DIGITAL')].descargable", contains(true)))
                .andReturn().getResponse().getContentAsString();
        long compraId = ((Number) JsonPath.read(body, "$.id")).longValue();
        assertThat(body).doesNotContain("4242424242424242").doesNotContain("\"123\"");

        get("/api/libros/" + fisico, lector).andExpect(jsonPath("$.stock").value(0)).andExpect(jsonPath("$.estado").value("AGOTADO"));
        get("/api/libros/" + digital, lector).andExpect(jsonPath("$.stock").value(4));
        get("/api/carrito", lector).andExpect(jsonPath("$.items", hasSize(0)));
        get("/api/compras/mias", lector).andExpect(jsonPath("$", hasSize(1)));
        get("/api/compras/" + compraId, lector).andExpect(status().isOk());
        get("/api/compras/" + compraId, nuevoUsuario()).andExpect(status().isForbidden());
        get("/api/compras/" + compraId, tokenAdmin()).andExpect(status().isOk());

        // CA-09: queda en el historial del usuario
        get("/api/historial", lector).andExpect(jsonPath("$[0].tipo").value("COMPRA"))
                .andExpect(jsonPath("$[0].monto").value(270.00))
                .andExpect(jsonPath("$[0].estado").value("PAGADA"));
        // Ya no se puede volver a comprar el mismo digital
        postJson("/api/carrito/items", lector, "{\"libroId\":" + digital + "}").andExpect(status().isConflict());
    }

    @Test
    void soloQuienComproPuedeDescargarYRecibeUnPdfValido() throws Exception {
        String vendedor = nuevoUsuario();
        String lector = nuevoUsuario();
        long digital = publicar(vendedor, libroJson("Cien años", "Gabriel García Márquez", "Novela", "DIGITAL", "VENTA", "99.00", 10));
        long fisico = publicar(vendedor, libroJson("Papel", "X", "G", "FISICO", "VENTA", "10.00", 1));

        postJson("/api/descargas/" + digital + "/enlace", lector, "").andExpect(status().isForbidden());
        agregar(lector, digital, 1);
        postJson("/api/compras/checkout", lector, pago(APROBADA, null)).andExpect(status().isCreated())
                .andExpect(jsonPath("$.modalidadEntrega").value("DIGITAL"));

        get("/api/compras/digitales", lector).andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].libro.id").value(digital))
                .andExpect(jsonPath("$[0].archivoSubido").value(false));

        String enlace = postJson("/api/descargas/" + digital + "/enlace", lector, "").andExpect(status().isOk())
                .andExpect(jsonPath("$.nombreArchivo").value("Cien-anos.pdf"))
                .andReturn().getResponse().getContentAsString();
        String url = JsonPath.read(enlace, "$.url");
        String token = url.substring(url.indexOf("token=") + 6);

        byte[] pdf = mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/descargas/archivo").param("token", token))
                .andExpect(status().isOk())
                .andExpect(content().contentType("application/pdf"))
                .andExpect(header().string("Content-Disposition", containsString("attachment")))
                .andReturn().getResponse().getContentAsByteArray();
        assertThat(new String(pdf, 0, 5, StandardCharsets.US_ASCII)).isEqualTo("%PDF-");

        // El token de descarga no sirve como sesión, y uno falso no descarga nada
        get("/api/auth/me", token).andExpect(status().isUnauthorized());
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/descargas/archivo").param("token", "falso"))
                .andExpect(status().isUnauthorized());
        // Libros físicos no se descargan
        postJson("/api/descargas/" + fisico + "/enlace", vendedor, "").andExpect(status().isBadRequest());
    }

    @Test
    void elDuenoSubeEpubYElCompradorLoDescarga() throws Exception {
        String vendedor = nuevoUsuario();
        String lector = nuevoUsuario();
        long digital = publicar(vendedor, libroJson("Con EPUB", "X", "G", "DIGITAL", "VENTA", "40.00", 10));
        long fisico = publicar(vendedor, libroJson("Sin archivo", "X", "G", "FISICO", "VENTA", "40.00", 10));

        MockMultipartFile epub = new MockMultipartFile("archivo", "mi-libro.epub", "application/epub+zip", epubMinimo());
        MockMultipartFile texto = new MockMultipartFile("archivo", "notas.pdf", "application/pdf", "hola".getBytes());

        mvc.perform(multipart("/api/libros/" + digital + "/archivo").file(texto).header("Authorization", "Bearer " + vendedor))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.mensaje").value("El archivo debe ser un PDF o un EPUB válido"));
        mvc.perform(multipart("/api/libros/" + digital + "/archivo").file(epub).header("Authorization", "Bearer " + lector))
                .andExpect(status().isForbidden());
        mvc.perform(multipart("/api/libros/" + fisico + "/archivo").file(epub).header("Authorization", "Bearer " + vendedor))
                .andExpect(status().isBadRequest());
        mvc.perform(multipart("/api/libros/" + digital + "/archivo").file(epub).header("Authorization", "Bearer " + vendedor))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.archivoTipo").value("EPUB"))
                .andExpect(jsonPath("$.archivoNombre").value("mi-libro.epub"));

        agregar(lector, digital, 1);
        postJson("/api/compras/checkout", lector, pago(APROBADA, null)).andExpect(status().isCreated());
        String url = JsonPath.read(postJson("/api/descargas/" + digital + "/enlace", lector, "")
                .andReturn().getResponse().getContentAsString(), "$.url");
        byte[] bytes = mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/descargas/archivo")
                        .param("token", url.substring(url.indexOf("token=") + 6)))
                .andExpect(status().isOk())
                .andExpect(content().contentType("application/epub+zip"))
                .andReturn().getResponse().getContentAsByteArray();
        assertThat(bytes).isEqualTo(epubMinimo());
    }

    @Test
    void historialFiltraPorTipo() throws Exception {
        String vendedor = nuevoUsuario();
        String lector = nuevoUsuario();
        long prestamo = publicar(vendedor, libroJson("Prestable", "X", "G", "FISICO", "PRESTAMO", null, 1));
        long venta = publicar(vendedor, libroJson("Vendible", "X", "G", "FISICO", "VENTA", "10.00", 1));
        postJson("/api/prestamos", lector, "{\"libroId\":" + prestamo + "}").andExpect(status().isCreated());
        agregar(lector, venta, 1);
        postJson("/api/compras/checkout", lector, pago(APROBADA, "ENVIO")).andExpect(status().isCreated());

        get("/api/historial", lector).andExpect(jsonPath("$", hasSize(2)));
        get("/api/historial?tipo=PRESTAMO", lector).andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].tipo").value("PRESTAMO")).andExpect(jsonPath("$[0].estado").value("ACTIVO"));
        get("/api/historial?tipo=compra", lector).andExpect(jsonPath("$", hasSize(1))).andExpect(jsonPath("$[0].titulo").value("Vendible"));
        get("/api/historial?tipo=OTRO", lector).andExpect(status().isBadRequest());
    }

    static byte[] epubMinimo() throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(out)) {
            ZipEntry mimetype = new ZipEntry("mimetype");
            zip.putNextEntry(mimetype);
            zip.write("application/epub+zip".getBytes(StandardCharsets.US_ASCII));
            zip.closeEntry();
            zip.putNextEntry(new ZipEntry("META-INF/container.xml"));
            zip.write("<container/>".getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
        }
        return out.toByteArray();
    }
}
