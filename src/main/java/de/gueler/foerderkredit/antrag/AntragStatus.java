package de.gueler.foerderkredit.antrag;

import java.util.Set;

/**
 * Bearbeitungsstatus eines Antrags und zugleich der Zustandsautomat des Workflows.
 *
 * <pre>
 * EINGEREICHT ──► IN_PRUEFUNG ──► WARTET_AUF_FREIGABE ──► BEWILLIGT (final)
 *                   ▲     │  │            │
 *                   │     ▼  │            └──► ABGELEHNT (final)
 *                 RUECKFRAGE └──► ABGELEHNT (final)
 *
 * ZURUECKGEZOGEN (final) ist aus jedem nicht-finalen Status erreichbar.
 *
 * Bewilligt wird nur aus WARTET_AUF_FREIGABE (Vier-Augen-Prinzip: Prüfen und Freigeben sind
 * zwei getrennte Schritte, die nicht dieselbe Person machen darf).
 * </pre>
 *
 * <p>Die erlaubten Übergänge stehen an genau einer Stelle: in {@link #erlaubteFolgestatus()}.
 * Der {@code switch} hat keinen {@code default}-Zweig. Kommt ein neuer Status hinzu, meldet der
 * Compiler deshalb einen Fehler, bis man auch dessen Übergänge festgelegt hat.
 */
public enum AntragStatus {
    EINGEREICHT,
    IN_PRUEFUNG,
    RUECKFRAGE,
    WARTET_AUF_FREIGABE,
    BEWILLIGT,
    ABGELEHNT,
    ZURUECKGEZOGEN;

    /** Alle Status, in die man aus diesem Status wechseln darf. */
    public Set<AntragStatus> erlaubteFolgestatus() {
        return switch (this) {
            case EINGEREICHT -> Set.of(IN_PRUEFUNG, ZURUECKGEZOGEN);
            case IN_PRUEFUNG -> Set.of(RUECKFRAGE, WARTET_AUF_FREIGABE, ABGELEHNT, ZURUECKGEZOGEN);
            case RUECKFRAGE -> Set.of(IN_PRUEFUNG, ZURUECKGEZOGEN);
            case WARTET_AUF_FREIGABE -> Set.of(BEWILLIGT, ABGELEHNT, ZURUECKGEZOGEN);
            case BEWILLIGT, ABGELEHNT, ZURUECKGEZOGEN -> Set.of();
        };
    }

    public boolean darfWechselnZu(AntragStatus neuerStatus) {
        return erlaubteFolgestatus().contains(neuerStatus);
    }

    /** Final heißt: Aus diesem Status gibt es keinen Ausweg mehr. */
    public boolean istFinal() {
        return erlaubteFolgestatus().isEmpty();
    }
}
