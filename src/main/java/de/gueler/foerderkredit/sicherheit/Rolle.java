package de.gueler.foerderkredit.sicherheit;

import java.util.Optional;

/**
 * Die Rollen der Anwendung. Die Namen sind identisch mit den Realm-Rollen in Keycloak.
 */
public enum Rolle {

    /** Hausbank: Anträge stellen und die Anträge der EIGENEN Hausbank lesen. */
    HAUSBANK_BERATER,
    /** Förderbank: Anträge prüfen. */
    FOERDERBANK_SACHBEARBEITER,
    /** Förderbank: Anträge freigeben. */
    FOERDERBANK_FREIGEBER,
    /** Nur lesen, einschließlich Audit. Darf nie etwas ändern. */
    REVISOR;

    /** Spring Security erwartet Rollen als "ROLE_..."-Authority, z. B. für {@code hasRole}. */
    public String authority() {
        return "ROLE_" + name();
    }

    /** Unbekannte Rollennamen aus dem Token (z. B. "offline_access") werden ignoriert. */
    public static Optional<Rolle> ausName(String name) {
        for (Rolle rolle : values()) {
            if (rolle.name().equals(name)) {
                return Optional.of(rolle);
            }
        }
        return Optional.empty();
    }
}
