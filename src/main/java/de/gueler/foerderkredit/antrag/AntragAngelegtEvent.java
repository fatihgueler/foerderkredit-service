package de.gueler.foerderkredit.antrag;

import java.util.UUID;

/**
 * Wird veröffentlicht, wenn ein Antrag angelegt wurde. Das Audit-Modul hört darauf und schreibt den
 * ersten Eintrag der Kette. Ein Ereignis statt eines direkten Aufrufs, weil {@code audit} schon von
 * {@code antrag} abhängt; ein Aufruf in die andere Richtung wäre ein Zyklus zwischen den Modulen.
 *
 * <p>Der Listener läuft synchron in derselben Transaktion wie das Anlegen: Entweder gibt es Antrag UND
 * Audit-Eintrag oder keins von beiden.
 */
public record AntragAngelegtEvent(UUID antragId, String bearbeiter) {
}
