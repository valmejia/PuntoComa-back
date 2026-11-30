package com.puntocoma.back.dto;

/** Enlace temporal y de un solo libro para descargar el archivo sin enviar el token de sesión en la URL. */
public record EnlaceDescargaResponse(String url, long expiraEnSegundos, String nombreArchivo) {}
