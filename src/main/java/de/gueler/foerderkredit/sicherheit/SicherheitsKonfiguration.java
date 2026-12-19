package de.gueler.foerderkredit.sicherheit;

import jakarta.servlet.DispatcherType;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import de.gueler.foerderkredit.begrenzung.BegrenzungsEinstellungen;
import de.gueler.foerderkredit.begrenzung.RateLimitFilter;
import de.gueler.foerderkredit.begrenzung.RateLimitService;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.security.oauth2.server.resource.web.authentication.BearerTokenAuthenticationFilter;
import tools.jackson.databind.json.JsonMapper;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter.ReferrerPolicy;

/**
 * Die Sicherheitsregeln der Anwendung an EINER Stelle.
 *
 * <ul>
 *   <li><b>Standard ist "alles verboten"</b>: Die letzte Regel {@code anyRequest().denyAll()} sperrt
 *       alles, was nicht oben ausdrücklich freigegeben ist. Ein neuer Endpunkt ist also erst nutzbar,
 *       wenn jemand ihn hier freigibt.</li>
 *   <li><b>Stateless</b>: Keine Sitzung, kein Cookie. Jeder Request bringt sein Token mit
 *       ({@code Authorization: Bearer ...}). Dadurch lassen sich beliebig viele Instanzen betreiben.</li>
 *   <li><b>Kein CSRF-Schutz nötig</b>: CSRF nutzt Cookies, die der Browser automatisch mitschickt.
 *       Hier gibt es keine Cookies, das Token wird von Hand mitgeschickt.</li>
 * </ul>
 */
@Configuration
@EnableWebSecurity
@EnableConfigurationProperties(SicherheitsEinstellungen.class)
public class SicherheitsKonfiguration {

    private static final String[] SWAGGER_PFADE = {"/v3/api-docs", "/v3/api-docs/**", "/swagger-ui.html", "/swagger-ui/**"};

    /**
     * Strenge Content-Security-Policy für die API: Sie liefert nur JSON, also darf die Antwort nichts laden,
     * nichts einbetten und nicht in einem Frame erscheinen.
     */
    static final String CSP_API = "default-src 'none'; frame-ancestors 'none'; base-uri 'none'; form-action 'none'";

    /** Die Swagger-Oberfläche braucht eigene Skripte und Styles derselben Herkunft. Sonst bleibt alles zu. */
    static final String CSP_SWAGGER = "default-src 'none'; script-src 'self'; style-src 'self' 'unsafe-inline'; "
            + "img-src 'self' data:; font-src 'self'; connect-src 'self'; frame-ancestors 'none'; "
            + "base-uri 'none'; form-action 'none'";

    private static final String PERMISSIONS_POLICY = "camera=(), microphone=(), geolocation=(), payment=()";

    /**
     * Prüft Tokens: Signatur gegen die öffentlichen Schlüssel von Keycloak (jwk-set-uri),
     * dazu Issuer, Audience und Ablaufzeit. Die Schlüssel werden beim ersten Request geladen,
     * die Anwendung startet also auch ohne laufendes Keycloak.
     */
    @Bean
    JwtDecoder jwtDecoder(SicherheitsEinstellungen einstellungen) {
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withJwkSetUri(einstellungen.jwkSetUri())
                .jwsAlgorithm(SignatureAlgorithm.RS256)
                .build();
        OAuth2TokenValidator<Jwt> validator =
                JwtValidierung.validator(einstellungen.issuer(), einstellungen.audience());
        decoder.setJwtValidator(validator);
        return decoder;
    }

    /**
     * Nur wenn ausdrücklich eingeschaltet (Profil "demo"): Swagger-UI und OpenAPI-JSON ohne Anmeldung.
     * Eigene Kette, weil die Oberfläche eine gelockerte Content-Security-Policy braucht. Die API selbst
     * behält ihre strenge Policy.
     */
    @Bean
    @Order(0)
    @ConditionalOnProperty(name = "foerderkredit.sicherheit.swagger-offen", havingValue = "true")
    SecurityFilterChain swaggerKette(HttpSecurity http) throws Exception {
        http
                .securityMatcher(SWAGGER_PFADE)
                .csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(sitzung -> sitzung.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .headers(kopf -> kopf
                        .contentSecurityPolicy(csp -> csp.policyDirectives(CSP_SWAGGER))
                        .referrerPolicy(referrer -> referrer.policy(ReferrerPolicy.NO_REFERRER)))
                .authorizeHttpRequests(regeln -> regeln.anyRequest().permitAll());
        return http.build();
    }

    /**
     * Health und Metriken auf dem Management-Port (Standard 8081), ohne Token: Der Port ist nur für den
     * Betrieb gedacht und wird nicht veröffentlicht (nicht im Compose-Setup, nicht über den Proxy). Auf dem
     * API-Port 8080 trifft dieser Matcher nie zu, dort bleibt {@code /actuator} gesperrt.
     */
    @Bean
    @Order(0)
    SecurityFilterChain betriebsKette(HttpSecurity http) throws Exception {
        http
                .securityMatcher(org.springframework.boot.security.autoconfigure.actuate.web.servlet.EndpointRequest.toAnyEndpoint())
                // CSRF bleibt hier eingeschaltet (Standard): Es gibt nur lesende Endpunkte, GET ist davon nicht betroffen.
                .sessionManagement(sitzung -> sitzung.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(regeln -> regeln.anyRequest().permitAll());
        return http.build();
    }

    /** Erlaubt Aufrufe aus dem Browser nur von den genannten Herkünften, mit genau den nötigen Headern. */
    static org.springframework.web.cors.CorsConfigurationSource corsQuelle(java.util.List<String> origins) {
        org.springframework.web.cors.CorsConfiguration konfig = new org.springframework.web.cors.CorsConfiguration();
        konfig.setAllowedOrigins(origins);
        konfig.setAllowedMethods(java.util.List.of("GET", "POST", "OPTIONS"));
        konfig.setAllowedHeaders(java.util.List.of("Authorization", "Content-Type", "If-Match", "Idempotency-Key"));
        // Ohne diese Freigabe kann JavaScript im Browser diese Antwort-Header nicht lesen.
        konfig.setExposedHeaders(java.util.List.of("ETag", "Location", "Retry-After", "Idempotency-Replayed"));
        konfig.setAllowCredentials(false); // Tokens kommen im Authorization-Header, nie als Cookie
        konfig.setMaxAge(java.time.Duration.ofMinutes(10));
        org.springframework.web.cors.UrlBasedCorsConfigurationSource quelle =
                new org.springframework.web.cors.UrlBasedCorsConfigurationSource();
        quelle.registerCorsConfiguration("/api/**", konfig);
        return quelle;
    }

    @Bean
    @Order(1)
    SecurityFilterChain apiKette(HttpSecurity http, ProblemFehlerAntworten fehlerAntworten,
                                 SicherheitsEinstellungen sicherheit,
                                 ObjectProvider<RateLimitService> rateLimitService,
                                 ObjectProvider<BegrenzungsEinstellungen> begrenzung,
                                 ObjectProvider<io.micrometer.core.instrument.MeterRegistry> metriken,
                                 JsonMapper jsonMapper) throws Exception {
        // Das Rate Limit gehört NACH die Token-Prüfung (erst dann kennt man den Benutzer). In reinen
        // Web-Slice-Tests gibt es den Zähler-Service nicht; dann entfällt der Filter.
        rateLimitService.ifAvailable(service -> http.addFilterAfter(
                new RateLimitFilter(service, begrenzung.getObject(), jsonMapper,
                        metriken.getIfAvailable()), BearerTokenAuthenticationFilter.class));
        http
                // CORS: nur die konfigurierten Herkünfte; die Preflight-Anfrage (OPTIONS) beantwortet dieser Filter
                // VOR der Anmeldung, weil Browser sie ohne Token senden.
                .cors(cors -> cors.configurationSource(corsQuelle(sicherheit.corsOrigins())))
                .csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(sitzung -> sitzung.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .headers(kopf -> kopf
                        .contentSecurityPolicy(csp -> csp.policyDirectives(CSP_API))
                        .referrerPolicy(referrer -> referrer.policy(ReferrerPolicy.NO_REFERRER))
                        .permissionsPolicyHeader(rechte -> rechte.policy(PERMISSIONS_POLICY))
                        .httpStrictTransportSecurity(hsts -> hsts.includeSubDomains(true).maxAgeInSeconds(31536000)))
                .oauth2ResourceServer(oauth -> oauth
                        .jwt(jwt -> jwt.jwtAuthenticationConverter(new JwtZuBenutzerKonverter()))
                        .authenticationEntryPoint(fehlerAntworten)
                        .accessDeniedHandler(fehlerAntworten))
                .exceptionHandling(fehler -> fehler
                        .authenticationEntryPoint(fehlerAntworten)
                        .accessDeniedHandler(fehlerAntworten))
                .authorizeHttpRequests(regeln -> {
                    // Fehlerseiten (/error) müssen erreichbar bleiben, sonst würde aus jedem Fehler ein 401.
                    regeln.dispatcherTypeMatchers(DispatcherType.ERROR).permitAll();
                    // --- Freigabe pro Endpunkt ---
                    regeln.requestMatchers(HttpMethod.POST, "/api/antraege")
                            .hasRole(Rolle.HAUSBANK_BERATER.name());
                    regeln.requestMatchers(HttpMethod.GET,
                                    "/api/antraege", "/api/antraege/{id}",
                                    "/api/antraege/{id}/tilgungsplan", "/api/antraege/{id}/historie",
                                    "/api/antraege/{id}/auszahlung")
                            .hasAnyRole(alleRollen());
                    // Auszahlung anfordern darf nur der Freigeber (wer bewilligt hat, zahlt auch aus).
                    regeln.requestMatchers(HttpMethod.POST, "/api/antraege/{id}/auszahlung")
                            .hasRole(Rolle.FOERDERBANK_FREIGEBER.name());
                    // Die Kettenprüfung des Audit-Logs ist ausschließlich für die Revision.
                    regeln.requestMatchers(HttpMethod.GET, "/api/antraege/{id}/audit/pruefung")
                            .hasRole(Rolle.REVISOR.name());
                    regeln.requestMatchers(HttpMethod.GET, "/api/foerderprogramme")
                            .hasAnyRole(alleRollen());
                    // Die Prüfung ist ein POST, ändert aber nichts: Sie berechnet nur. Daher gilt sie als lesend.
                    regeln.requestMatchers(HttpMethod.POST, "/api/antraege/{id}/pruefung")
                            .hasAnyRole(alleRollen());
                    // Wer welchen Zielstatus setzen darf, entscheidet zusätzlich die StatuswechselBerechtigung.
                    regeln.requestMatchers(HttpMethod.POST, "/api/antraege/{id}/statuswechsel")
                            .hasAnyRole(Rolle.HAUSBANK_BERATER.name(),
                                    Rolle.FOERDERBANK_SACHBEARBEITER.name(),
                                    Rolle.FOERDERBANK_FREIGEBER.name());
                    // --- Alles andere ist verboten ---
                    regeln.anyRequest().denyAll();
                });
        return http.build();
    }

    private static String[] alleRollen() {
        return java.util.Arrays.stream(Rolle.values()).map(Rolle::name).toArray(String[]::new);
    }
}
