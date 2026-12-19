package de.gueler.foerderkredit.workflow;

import de.gueler.foerderkredit.antrag.AntragStatus;
import de.gueler.foerderkredit.sicherheit.Benutzer;
import de.gueler.foerderkredit.sicherheit.KeineBerechtigungException;
import de.gueler.foerderkredit.sicherheit.Rolle;
import java.util.EnumMap;
import java.util.Map;
import java.util.Set;

/**
 * Wer welchen ZIELSTATUS setzen darf. Ob der Übergang vom aktuellen Status aus erlaubt ist,
 * entscheidet weiterhin allein {@link AntragStatus}. Hier geht es nur um die Rolle.
 *
 * <p>Ein Zielstatus ohne Eintrag ist für niemanden erlaubt (wie "alles verboten" bei den Endpunkten).
 */
public final class StatuswechselBerechtigung {

    private static final Map<AntragStatus, Set<Rolle>> ERLAUBTE_ROLLEN = new EnumMap<>(AntragStatus.class);

    static {
        ERLAUBTE_ROLLEN.put(AntragStatus.IN_PRUEFUNG, Set.of(Rolle.FOERDERBANK_SACHBEARBEITER));
        ERLAUBTE_ROLLEN.put(AntragStatus.RUECKFRAGE, Set.of(Rolle.FOERDERBANK_SACHBEARBEITER));
        ERLAUBTE_ROLLEN.put(AntragStatus.WARTET_AUF_FREIGABE, Set.of(Rolle.FOERDERBANK_SACHBEARBEITER));
        ERLAUBTE_ROLLEN.put(AntragStatus.ABGELEHNT,
                Set.of(Rolle.FOERDERBANK_SACHBEARBEITER, Rolle.FOERDERBANK_FREIGEBER));
        ERLAUBTE_ROLLEN.put(AntragStatus.BEWILLIGT, Set.of(Rolle.FOERDERBANK_FREIGEBER));
        ERLAUBTE_ROLLEN.put(AntragStatus.ZURUECKGEZOGEN,
                Set.of(Rolle.HAUSBANK_BERATER, Rolle.FOERDERBANK_SACHBEARBEITER));
    }

    private StatuswechselBerechtigung() {
    }

    public static Set<Rolle> erlaubteRollen(AntragStatus zielstatus) {
        return ERLAUBTE_ROLLEN.getOrDefault(zielstatus, Set.of());
    }

    /** @throws KeineBerechtigungException (403), wenn keine der Rollen des Benutzers den Zielstatus setzen darf */
    public static void pruefe(Benutzer benutzer, AntragStatus zielstatus) {
        if (!benutzer.hatEineDerRollen(erlaubteRollen(zielstatus))) {
            throw new KeineBerechtigungException(
                    "Mit Ihrer Rolle darf der Status " + zielstatus + " nicht gesetzt werden.");
        }
    }
}
