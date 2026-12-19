package de.gueler.foerderkredit.sicherheit;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/**
 * Antworten für 401 (nicht angemeldet / Token ungültig) und 403 (angemeldet, aber nicht erlaubt)
 * im selben Format wie alle anderen Fehler: RFC 9457 {@code application/problem+json}.
 *
 * <p>Die Spring-Security-Filter laufen VOR den Controllern. Deshalb erreicht der
 * {@code GlobalExceptionHandler} diese Fehler nicht, und sie brauchen eigene Handler.
 *
 * <p>Die Meldungen sind absichtlich allgemein: Sie verraten nicht, WARUM ein Token abgelehnt wurde
 * (abgelaufen, falsche Signatur, falsche Audience), damit Angreifer daraus nichts lernen.
 */
@Component
public class ProblemFehlerAntworten implements AuthenticationEntryPoint, AccessDeniedHandler {

    private final JsonMapper jsonMapper;

    public ProblemFehlerAntworten(JsonMapper jsonMapper) {
        this.jsonMapper = jsonMapper;
    }

    @Override
    public void commence(HttpServletRequest request, HttpServletResponse response,
                         AuthenticationException ausnahme) throws IOException {
        // Ohne diesen Header weiß ein Client nicht, wie er sich anmelden soll (RFC 6750).
        boolean tokenMitgeschickt = request.getHeader("Authorization") != null;
        response.setHeader("WWW-Authenticate", tokenMitgeschickt ? "Bearer error=\"invalid_token\"" : "Bearer");
        schreibe(request, response, HttpStatus.UNAUTHORIZED, "Nicht angemeldet",
                "Anmeldung erforderlich oder das Token ist ungültig.");
    }

    @Override
    public void handle(HttpServletRequest request, HttpServletResponse response,
                       AccessDeniedException ausnahme) throws IOException {
        schreibe(request, response, HttpStatus.FORBIDDEN, "Zugriff verweigert",
                "Für diese Aktion fehlt die Berechtigung.");
    }

    private void schreibe(HttpServletRequest request, HttpServletResponse response,
                          HttpStatus status, String titel, String detail) throws IOException {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setTitle(titel);
        problem.setInstance(java.net.URI.create(request.getRequestURI()));
        response.setStatus(status.value());
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        response.setCharacterEncoding("UTF-8");
        response.getWriter().write(jsonMapper.writeValueAsString(problem));
    }
}
