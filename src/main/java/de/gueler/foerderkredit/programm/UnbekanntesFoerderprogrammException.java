package de.gueler.foerderkredit.programm;

/** Der angegebene Programm-Code existiert nicht (wird zu HTTP 400). */
public class UnbekanntesFoerderprogrammException extends RuntimeException {

    public UnbekanntesFoerderprogrammException(String code) {
        super("Das Förderprogramm '" + code + "' gibt es nicht. Erlaubte Programme: GET /api/foerderprogramme.");
    }
}
