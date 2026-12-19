package de.gueler.foerderkredit.sicherheit;

import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtValidators;

/**
 * Die Prüfregeln für ein Token, getrennt von der Beschaffung der Schlüssel, damit sie sich
 * ohne Keycloak testen lassen.
 *
 * <p>Die Signatur prüft der Decoder (NimbusJwtDecoder) mit den öffentlichen Schlüsseln. Hier kommen
 * die inhaltlichen Prüfungen: Ablaufzeit, Issuer und Audience.
 */
public final class JwtValidierung {

    private JwtValidierung() {
    }

    public static OAuth2TokenValidator<Jwt> validator(String issuer, String audience) {
        // createDefaultWithIssuer prüft "exp"/"nbf" (zeitliche Gültigkeit) UND den Issuer.
        return new DelegatingOAuth2TokenValidator<>(
                JwtValidators.createDefaultWithIssuer(issuer),
                new AudienceValidator(audience));
    }

    /** Das Token muss ausdrücklich für DIESE API ausgestellt sein, nicht für irgendeine andere. */
    static final class AudienceValidator implements OAuth2TokenValidator<Jwt> {

        private final String erwarteteAudience;

        AudienceValidator(String erwarteteAudience) {
            this.erwarteteAudience = erwarteteAudience;
        }

        @Override
        public OAuth2TokenValidatorResult validate(Jwt token) {
            if (token.getAudience() != null && token.getAudience().contains(erwarteteAudience)) {
                return OAuth2TokenValidatorResult.success();
            }
            return OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token",
                    "Das Token ist nicht für diese API ausgestellt (Audience).", null));
        }
    }
}
