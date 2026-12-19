package de.gueler.foerderkredit.sicherheit;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.NoSuchAlgorithmException;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Map;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;

/**
 * Erzeugt echt signierte Test-Tokens (RS256) mit einem Schlüsselpaar, das nur im Test existiert.
 * Dadurch lässt sich die echte Prüfkette ohne Keycloak testen, auch mit absichtlich falschen Tokens.
 */
public final class TestTokens {

    public static final String ISSUER = "http://test-aussteller/realms/foerderkredit";
    public static final String AUDIENCE = "foerderkredit-api";

    private final RSAPrivateKey privaterSchluessel;
    private final RSAPublicKey oeffentlicherSchluessel;

    public TestTokens() {
        KeyPair paar = neuesSchluesselpaar();
        this.privaterSchluessel = (RSAPrivateKey) paar.getPrivate();
        this.oeffentlicherSchluessel = (RSAPublicKey) paar.getPublic();
    }

    /** Ein Decoder, der genau die Produktions-Prüfregeln nutzt, aber mit dem Testschlüssel. */
    public JwtDecoder decoder() {
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withPublicKey(oeffentlicherSchluessel).build();
        decoder.setJwtValidator(JwtValidierung.validator(ISSUER, AUDIENCE));
        return decoder;
    }

    public Builder token() {
        return new Builder();
    }

    private static KeyPair neuesSchluesselpaar() {
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(2048);
            return generator.generateKeyPair();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Ein gültiges Token für einen Sachbearbeiter. Tests ändern nur das, worum es ihnen geht. */
    public final class Builder {
        private String issuer = ISSUER;
        private List<String> audience = List.of(AUDIENCE);
        private String benutzername = "sachbearbeiter";
        private List<String> rollen = List.of("FOERDERBANK_SACHBEARBEITER");
        private List<String> gruppen = null;
        private Instant ablauf = Instant.now().plusSeconds(300);
        private RSAPrivateKey signierMit = privaterSchluessel;

        public Builder issuer(String issuer) {
            this.issuer = issuer;
            return this;
        }

        public Builder audience(String... audience) {
            this.audience = List.of(audience);
            return this;
        }

        public Builder benutzername(String benutzername) {
            this.benutzername = benutzername;
            return this;
        }

        public Builder rollen(String... rollen) {
            this.rollen = List.of(rollen);
            return this;
        }

        public Builder gruppen(String... gruppen) {
            this.gruppen = List.of(gruppen);
            return this;
        }

        public Builder abgelaufen() {
            this.ablauf = Instant.now().minusSeconds(3600);
            return this;
        }

        /** Signiert mit einem ANDEREN Schlüssel, so wie es ein Angreifer täte. */
        public Builder mitFremdemSchluessel() {
            this.signierMit = (RSAPrivateKey) neuesSchluesselpaar().getPrivate();
            return this;
        }

        public String bauen() {
            try {
                JWTClaimsSet.Builder claims = new JWTClaimsSet.Builder()
                        .issuer(issuer)
                        .audience(audience)
                        .subject("1234")
                        .issueTime(Date.from(Instant.now().minusSeconds(10)))
                        .expirationTime(Date.from(ablauf))
                        .claim("preferred_username", benutzername)
                        .claim("realm_access", Map.of("roles", rollen));
                if (gruppen != null) {
                    claims.claim("groups", gruppen);
                }
                SignedJWT jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.RS256), claims.build());
                jwt.sign(new RSASSASigner(signierMit));
                return jwt.serialize();
            } catch (JOSEException e) {
                throw new IllegalStateException(e);
            }
        }
    }
}
