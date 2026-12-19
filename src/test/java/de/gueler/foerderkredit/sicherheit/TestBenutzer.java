package de.gueler.foerderkredit.sicherheit;

import java.time.Instant;
import java.util.Set;
import org.springframework.security.oauth2.jwt.Jwt;

/**
 * Fertige Anmeldungen für Tests, ohne Keycloak und ohne echtes Token.
 * Nutzung im MockMvc: {@code .with(authentication(TestBenutzer.berater("hausbank-nord")))}.
 */
public final class TestBenutzer {

    private TestBenutzer() {
    }

    public static BenutzerAuthentication berater(String hausbankId) {
        return anmeldung("berater-" + hausbankId, hausbankId, Rolle.HAUSBANK_BERATER);
    }

    public static BenutzerAuthentication sachbearbeiter() {
        return anmeldung("sachbearbeiter", null, Rolle.FOERDERBANK_SACHBEARBEITER);
    }

    public static BenutzerAuthentication freigeber() {
        return anmeldung("freigeber", null, Rolle.FOERDERBANK_FREIGEBER);
    }

    public static BenutzerAuthentication sachbearbeiterUndFreigeber() {
        return anmeldung("sachbearbeiter-freigeber", null,
                Rolle.FOERDERBANK_SACHBEARBEITER, Rolle.FOERDERBANK_FREIGEBER);
    }

    public static BenutzerAuthentication revisor() {
        return anmeldung("revisor", null, Rolle.REVISOR);
    }

    /** Der Benutzer ohne Authentication-Hülle, für Service-Tests. */
    public static Benutzer benutzer(BenutzerAuthentication anmeldung) {
        return (Benutzer) anmeldung.getPrincipal();
    }

    public static BenutzerAuthentication anmeldung(String kennung, String hausbankId, Rolle... rollen) {
        Benutzer benutzer = new Benutzer(kennung, hausbankId, Set.of(rollen));
        Jwt token = Jwt.withTokenValue("test-token")
                .header("alg", "none")
                .subject(kennung)
                .issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(300))
                .build();
        return new BenutzerAuthentication(benutzer, token,
                Set.of(rollen).stream()
                        .map(rolle -> new org.springframework.security.core.authority.SimpleGrantedAuthority(rolle.authority()))
                        .toList());
    }
}
