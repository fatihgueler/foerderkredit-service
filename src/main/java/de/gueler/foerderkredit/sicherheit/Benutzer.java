package de.gueler.foerderkredit.sicherheit;

import java.util.EnumSet;
import java.util.Set;

/**
 * Der angemeldete Benutzer, so wie ihn das Token beschreibt. Das ist die EINZIGE Quelle für
 * Bearbeiter, Rollen und Hausbank. Nichts davon darf aus einem Request-Body kommen.
 *
 * @param kennung    Benutzername aus dem Token (Claim {@code preferred_username}), wird im Audit-Log gespeichert
 * @param hausbankId Mandant des Hausbank-Beraters, sonst {@code null} (Förderbank und Revisor sehen alle Hausbanken)
 * @param rollen     Rollen aus dem Token
 */
public record Benutzer(String kennung, String hausbankId, Set<Rolle> rollen) {

    public Benutzer {
        rollen = rollen.isEmpty() ? EnumSet.noneOf(Rolle.class) : EnumSet.copyOf(rollen);
    }

    public boolean hat(Rolle rolle) {
        return rollen.contains(rolle);
    }

    public boolean hatEineDerRollen(Set<Rolle> gesuchte) {
        return gesuchte.stream().anyMatch(rollen::contains);
    }

    /** Hausbank-Berater sehen nur Anträge der eigenen Hausbank (Mandantentrennung). */
    public boolean istHausbankBerater() {
        return hat(Rolle.HAUSBANK_BERATER);
    }

    /** Die Rollen enthalten bewusst nichts Geheimes, trotzdem steht im Log nur die Kennung. */
    @Override
    public String toString() {
        return "Benutzer[" + kennung + "]";
    }
}
