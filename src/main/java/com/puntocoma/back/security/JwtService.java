package com.puntocoma.back.security;

import com.puntocoma.back.entity.Usuario;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.util.Date;
import java.util.Optional;

/** Genera y valida los tokens JWT (HS256) con expiración configurable. */
@Service
public class JwtService {

    private final SecretKey clave;
    private final long expiracionMs;

    public JwtService(@Value("${app.jwt.secret}") String secreto,
                      @Value("${app.jwt.expiration-ms}") long expiracionMs) {
        byte[] bytes = secreto.getBytes(StandardCharsets.UTF_8);
        if (bytes.length < 32) {
            throw new IllegalStateException("app.jwt.secret debe tener al menos 32 caracteres");
        }
        this.clave = Keys.hmacShaKeyFor(bytes);
        this.expiracionMs = expiracionMs;
    }

    public String generarToken(Usuario usuario) {
        Date ahora = new Date();
        return Jwts.builder()
                .subject(usuario.getEmail())
                .claim("id", usuario.getId())
                .claim("nombre", usuario.getNombre())
                .claim("rol", usuario.getRol().name())
                .issuedAt(ahora)
                .expiration(new Date(ahora.getTime() + expiracionMs))
                .signWith(clave)
                .compact();
    }

    /** Devuelve el email (subject) si el token de sesión es válido y no ha expirado. */
    public Optional<String> validarYObtenerEmail(String token) {
        return leer(token)
                .filter(c -> c.get("proposito") == null) // un enlace de descarga no sirve como sesión
                .map(Claims::getSubject);
    }

    /** Token corto que autoriza descargar UN libro, para usarlo en un enlace sin exponer la sesión. */
    public String generarTokenDescarga(Long usuarioId, Long libroId, long segundos) {
        Date ahora = new Date();
        return Jwts.builder()
                .subject("descarga")
                .claim("proposito", "descarga")
                .claim("usuarioId", usuarioId)
                .claim("libroId", libroId)
                .issuedAt(ahora)
                .expiration(new Date(ahora.getTime() + segundos * 1000))
                .signWith(clave)
                .compact();
    }

    /** Devuelve el id del libro autorizado por un token de descarga válido. */
    public Optional<Long> validarDescarga(String token) {
        return leer(token)
                .filter(c -> "descarga".equals(c.get("proposito")))
                .map(c -> c.get("libroId", Number.class))
                .map(Number::longValue);
    }

    /** Enlace temporal para un reporte PDF (sólo staff lo puede generar). */
    public String generarTokenReporte(String tipo, String desde, String hasta, String generadoPor, long segundos) {
        Date ahora = new Date();
        return Jwts.builder()
                .subject("reporte")
                .claim("proposito", "reporte")
                .claim("tipo", tipo)
                .claim("desde", desde)
                .claim("hasta", hasta)
                .claim("por", generadoPor)
                .issuedAt(ahora)
                .expiration(new Date(ahora.getTime() + segundos * 1000))
                .signWith(clave)
                .compact();
    }

    public Optional<Claims> validarReporte(String token) {
        return leer(token).filter(c -> "reporte".equals(c.get("proposito")));
    }

    private Optional<Claims> leer(String token) {
        try {
            return Optional.of(Jwts.parser().verifyWith(clave).build().parseSignedClaims(token).getPayload());
        } catch (JwtException | IllegalArgumentException e) {
            return Optional.empty();
        }
    }

    public long getExpiracionMs() { return expiracionMs; }
}
