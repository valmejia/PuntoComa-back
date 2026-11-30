package com.puntocoma.back.service;

import com.puntocoma.back.dto.CheckoutRequest;
import com.puntocoma.back.exception.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.YearMonth;

/**
 * Pasarela de pago SIMULADA (fuera de alcance: pasarelas reales). No se cobra nada ni se guarda la tarjeta.
 * Reglas para probar:
 * - Cualquier número válido (algoritmo de Luhn) y no vencido se aprueba, p. ej. 4242 4242 4242 4242.
 * - 4000 0000 0000 0002 siempre se rechaza (fondos insuficientes) para probar el flujo alterno de CU-07.
 */
@Service
public class PagoSimuladoService {

    public static final String TARJETA_RECHAZADA = "4000000000000002";

    private final Clock clock;

    public PagoSimuladoService(Clock clock) {
        this.clock = clock;
    }

    /** Valida y "cobra". Devuelve la descripción segura del método de pago, p. ej. "Visa •• 4242". */
    public String cobrar(CheckoutRequest.Tarjeta t) {
        String numero = t.numero().replaceAll("[\\s-]", "");
        if (!numero.matches("\\d{13,19}") || !luhn(numero)) {
            throw ApiException.badRequest("El número de tarjeta no es válido");
        }
        String[] mmaa = t.vencimiento().split("/");
        YearMonth vence = YearMonth.of(2000 + Integer.parseInt(mmaa[1]), Integer.parseInt(mmaa[0]));
        if (vence.isBefore(YearMonth.now(clock))) {
            throw ApiException.badRequest("La tarjeta está vencida");
        }
        if (TARJETA_RECHAZADA.equals(numero)) {
            throw new ApiException(HttpStatus.PAYMENT_REQUIRED, "Pago rechazado: fondos insuficientes. Intenta con otra tarjeta.");
        }
        return marca(numero) + " •• " + numero.substring(numero.length() - 4);
    }

    static boolean luhn(String numero) {
        int suma = 0;
        boolean doble = false;
        for (int i = numero.length() - 1; i >= 0; i--) {
            int d = numero.charAt(i) - '0';
            if (doble) {
                d *= 2;
                if (d > 9) d -= 9;
            }
            suma += d;
            doble = !doble;
        }
        return suma % 10 == 0;
    }

    static String marca(String numero) {
        if (numero.startsWith("4")) return "Visa";
        if (numero.matches("^5[1-5].*") || numero.matches("^2[2-7].*")) return "Mastercard";
        if (numero.matches("^3[47].*")) return "Amex";
        return "Tarjeta";
    }
}
