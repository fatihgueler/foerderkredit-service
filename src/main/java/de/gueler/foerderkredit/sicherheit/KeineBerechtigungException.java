package de.gueler.foerderkredit.sicherheit;

/** Der Benutzer ist angemeldet, darf diese Aktion aber nicht ausführen (HTTP 403). */
public class KeineBerechtigungException extends RuntimeException {

    public KeineBerechtigungException(String meldung) {
        super(meldung);
    }
}
