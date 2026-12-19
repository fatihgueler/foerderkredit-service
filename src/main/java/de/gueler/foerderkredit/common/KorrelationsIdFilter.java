package de.gueler.foerderkredit.common;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.UUID;
import java.util.regex.Pattern;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Gibt jeder Anfrage eine Korrelations-ID: Sie steht in jeder Logzeile dieser Anfrage (über den MDC)
 * und in der Antwort (Header {@code X-Correlation-Id}). Mit ihr findet man alle Logzeilen eines Aufrufs,
 * auch über mehrere Instanzen hinweg.
 *
 * <p>Schickt der Client selbst eine ID mit, wird sie nur übernommen, wenn sie harmlos aussieht
 * (Buchstaben, Ziffern, Bindestrich, 8 bis 64 Zeichen). Sonst entsteht eine neue. So kann niemand
 * Zeilenumbrüche oder Fremdtext ins Log einschleusen (Log Injection).
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class KorrelationsIdFilter extends OncePerRequestFilter {

    public static final String HEADER = "X-Correlation-Id";
    public static final String MDC_SCHLUESSEL = "korrelationsId";
    private static final Pattern ERLAUBT = Pattern.compile("[A-Za-z0-9-]{8,64}");

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String id = request.getHeader(HEADER);
        if (id == null || !ERLAUBT.matcher(id).matches()) {
            id = UUID.randomUUID().toString();
        }
        MDC.put(MDC_SCHLUESSEL, id);
        response.setHeader(HEADER, id);
        try {
            chain.doFilter(request, response);
        } finally {
            MDC.remove(MDC_SCHLUESSEL); // Threads werden wiederverwendet: nichts darf an der nächsten Anfrage hängen
        }
    }
}
