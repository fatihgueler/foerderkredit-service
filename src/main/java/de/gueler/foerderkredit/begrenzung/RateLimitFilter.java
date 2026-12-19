package de.gueler.foerderkredit.begrenzung;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;
import tools.jackson.databind.json.JsonMapper;

/**
 * Begrenzt die Anfragen je Benutzer. Der Filter hängt IN der Sicherheitskette NACH der Token-Prüfung:
 * Erst dann ist bekannt, wer anfragt. Angemeldete Benutzer zählen nach Kennung (getrennt für Lesen und
 * Schreiben), Anfragen ganz ohne Anmeldung nach IP-Adresse.
 *
 * <p>Der Filter ist absichtlich KEIN Spring-Bean (sonst würde der Servlet-Container ihn zusätzlich VOR der
 * Sicherheitskette einhängen). Die Sicherheitskonfiguration erzeugt ihn selbst.
 *
 * <p>Grenze: Anfragen mit einem ungültigen Token beantwortet schon die Token-Prüfung mit 401, bevor dieser
 * Filter läuft. Gegen Dauerbeschuss mit kaputten Tokens hilft nur ein Limit am Reverse Proxy.
 */
public class RateLimitFilter extends OncePerRequestFilter {

    private final RateLimitService service;
    private final BegrenzungsEinstellungen einstellungen;
    private final JsonMapper jsonMapper;
    private final io.micrometer.core.instrument.MeterRegistry metriken;

    public RateLimitFilter(RateLimitService service, BegrenzungsEinstellungen einstellungen, JsonMapper jsonMapper,
                           io.micrometer.core.instrument.MeterRegistry metriken) {
        this.service = service;
        this.einstellungen = einstellungen;
        this.jsonMapper = jsonMapper;
        this.metriken = metriken;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        if (!einstellungen.aktiv()) {
            chain.doFilter(request, response);
            return;
        }
        boolean schreibend = !(HttpMethod.GET.matches(request.getMethod()) || HttpMethod.HEAD.matches(request.getMethod())
                || HttpMethod.OPTIONS.matches(request.getMethod()));
        Authentication anmeldung = SecurityContextHolder.getContext().getAuthentication();
        boolean angemeldet = anmeldung != null && anmeldung.isAuthenticated()
                && !(anmeldung instanceof AnonymousAuthenticationToken);

        String schluessel;
        int limit;
        if (angemeldet) {
            schluessel = "benutzer:" + anmeldung.getName() + (schreibend ? ":schreiben" : ":lesen");
            limit = schreibend ? einstellungen.schreibenProFenster() : einstellungen.lesenProFenster();
        } else {
            schluessel = "ip:" + request.getRemoteAddr();
            limit = einstellungen.anonymProFenster();
        }
        // Der Schlüssel enthält Benutzereingaben (Kennung kommt aus dem Token); die Länge wird begrenzt.
        if (schluessel.length() > 180) {
            schluessel = schluessel.substring(0, 180);
        }

        RateLimitService.Entscheidung entscheidung = service.pruefe(schluessel, limit);
        response.setHeader("X-RateLimit-Limit", String.valueOf(limit));
        if (!entscheidung.erlaubt()) {
            if (metriken != null) {
                metriken.counter("foerderkredit.ratelimit.abgelehnt", "art", angemeldet ? "benutzer" : "anonym").increment();
            }
            response.setHeader("Retry-After", String.valueOf(entscheidung.sekundenBisZurueckgesetzt()));
            ProblemAntwort.schreibe(jsonMapper, request, response, HttpStatus.TOO_MANY_REQUESTS, "Zu viele Anfragen",
                    "Das Anfragelimit ist erreicht. Bitte in " + entscheidung.sekundenBisZurueckgesetzt()
                            + " Sekunden erneut versuchen.");
            return;
        }
        chain.doFilter(request, response);
    }
}
