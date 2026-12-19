package de.gueler.foerderkredit.sicherheit;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Einstellungen aus {@code application.yml} (Präfix {@code foerderkredit.sicherheit}).
 *
 * @param issuer      erwarteter Aussteller (Claim {@code iss}), z. B. die Keycloak-Realm-URL
 * @param jwkSetUri   Adresse der öffentlichen Schlüssel des Ausstellers zur Prüfung der Signatur
 * @param audience    das Token muss für diese Zielgruppe (Claim {@code aud}) ausgestellt sein
 * @param swaggerOffen wenn {@code true}, sind Swagger-UI und OpenAPI-JSON ohne Anmeldung erreichbar (nur Demo)
 */
@ConfigurationProperties("foerderkredit.sicherheit")
public record SicherheitsEinstellungen(
        String issuer,
        String jwkSetUri,
        String audience,
        @DefaultValue("false") boolean swaggerOffen) {
}
