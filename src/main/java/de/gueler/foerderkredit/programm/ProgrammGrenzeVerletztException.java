package de.gueler.foerderkredit.programm;

import java.util.List;

/** Betrag oder Laufzeit liegen außerhalb der Grenzen des gewählten Programms (wird zu HTTP 422). */
public class ProgrammGrenzeVerletztException extends RuntimeException {

    private final List<String> verstoesse;

    public ProgrammGrenzeVerletztException(List<String> verstoesse) {
        super(String.join(" ", verstoesse));
        this.verstoesse = List.copyOf(verstoesse);
    }

    public List<String> getVerstoesse() {
        return verstoesse;
    }
}
