package de.gueler.foerderkredit.antrag;

/** Der Client kennt nur eine alte Version des Antrags (HTTP 412 Precondition Failed). */
public class VeralteteVersionException extends RuntimeException {

    private final long aktuelleVersion;

    public VeralteteVersionException(long erwartet, long aktuelleVersion) {
        super("Der Antrag wurde seit dem Lesen geändert (bekannte Version " + erwartet
                + ", aktuelle Version " + aktuelleVersion + "). Bitte neu laden.");
        this.aktuelleVersion = aktuelleVersion;
    }

    public long getAktuelleVersion() {
        return aktuelleVersion;
    }
}
