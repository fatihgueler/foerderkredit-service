package de.gueler.foerderkredit.programm;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import org.hibernate.annotations.Immutable;

/** Ein (frei erfundenes) Förderprogramm mit Zinssatz, Höchstbetrag und erlaubten Laufzeiten. */
@Entity
@Immutable
@Table(name = "foerderprogramm")
public class Foerderprogramm {

    @Id
    @Column(name = "code", length = 40)
    private String code;

    @Column(name = "name", nullable = false, length = 200)
    private String name;

    @Column(name = "zinssatz_prozent", nullable = false, precision = 5, scale = 3)
    private BigDecimal zinssatzProzent;

    @Column(name = "hoechstbetrag", nullable = false, precision = 15, scale = 2)
    private BigDecimal hoechstbetrag;

    @Column(name = "min_laufzeit_jahre", nullable = false)
    private int minLaufzeitJahre;

    @Column(name = "max_laufzeit_jahre", nullable = false)
    private int maxLaufzeitJahre;

    /** Nur für JPA/Hibernate. */
    protected Foerderprogramm() {
    }

    public Foerderprogramm(String code, String name, BigDecimal zinssatzProzent, BigDecimal hoechstbetrag,
                           int minLaufzeitJahre, int maxLaufzeitJahre) {
        this.code = code;
        this.name = name;
        this.zinssatzProzent = zinssatzProzent;
        this.hoechstbetrag = hoechstbetrag;
        this.minLaufzeitJahre = minLaufzeitJahre;
        this.maxLaufzeitJahre = maxLaufzeitJahre;
    }

    /** Alle Verstöße gegen die Grenzen des Programms (leer, wenn der Antrag hineinpasst). */
    public List<String> verstoesseGegenGrenzen(BigDecimal kreditbetrag, int laufzeitJahre) {
        List<String> verstoesse = new ArrayList<>();
        if (kreditbetrag.compareTo(hoechstbetrag) > 0) {
            verstoesse.add("Der Kreditbetrag " + kreditbetrag + " € übersteigt den Höchstbetrag von "
                    + hoechstbetrag + " € des Programms " + code + ".");
        }
        if (laufzeitJahre < minLaufzeitJahre || laufzeitJahre > maxLaufzeitJahre) {
            verstoesse.add("Die Laufzeit von " + laufzeitJahre + " Jahren liegt nicht zwischen "
                    + minLaufzeitJahre + " und " + maxLaufzeitJahre + " Jahren (Programm " + code + ").");
        }
        return verstoesse;
    }

    public String getCode() {
        return code;
    }

    public String getName() {
        return name;
    }

    public BigDecimal getZinssatzProzent() {
        return zinssatzProzent;
    }

    public BigDecimal getHoechstbetrag() {
        return hoechstbetrag;
    }

    public int getMinLaufzeitJahre() {
        return minLaufzeitJahre;
    }

    public int getMaxLaufzeitJahre() {
        return maxLaufzeitJahre;
    }
}
