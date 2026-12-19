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
 * @param corsOrigins  Browser-Herkünfte, die die API aufrufen dürfen (CORS). Nur genau diese, nie {@code *}
 */
@ConfigurationProperties("foerderkredit.sicherheit")
public record SicherheitsEinstellungen(
        String issuer,
        String jwkSetUri,
        String audience,
        @DefaultValue("false") boolean swaggerOffen,
        @DefaultValue("http://localhost:5173") java.util.List<String> corsOrigins) {

    public SicherheitsEinstellungen {
        corsOrigins = corsOrigins == null ? java.util.List.of() : java.util.List.copyOf(corsOrigins);
        // Ein Platzhalter würde jeder Webseite erlauben, die API mit dem Token des Benutzers aufzurufen.
        if (corsOrigins.stream().anyMatch(o -> o.contains("*"))) {
            throw new IllegalStateException("foerderkredit.sicherheit.cors-origins darf keinen Platzhalter (*) enthalten");
        }
    }
}
