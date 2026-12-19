package de.gueler.foerderkredit.audit;

import de.gueler.foerderkredit.antrag.Antrag;
import de.gueler.foerderkredit.antrag.AntragService;
import de.gueler.foerderkredit.sicherheit.Benutzer;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Prüft die HMAC-Kette eines Antrags: Rechnet jeden HMAC neu aus und vergleicht ihn mit dem gespeicherten.
 *
 * <p>Erkannt werden: geänderte Felder, gelöschte Einträge in der Mitte (Lücke in der Nummerierung),
 * vertauschte Einträge, eingeschobene Einträge ohne gültigen HMAC und abgeschnittene Einträge am Ende
 * (der letzte Eintrag muss zum aktuellen Status des Antrags passen).
 *
 * <p>Grenzen (stehen auch in der README): Wer den HMAC-Schlüssel kennt, kann gültige Einträge fälschen.
 * Wer ALLE Einträge löscht oder eine ganze Kette samt Status zurücksetzt, wird nur über den Statusabgleich
 * bemerkt. Die Markierung "vor der Kette" ist nicht kryptografisch geschützt, wird aber auf Plausibilität
 * geprüft.
 */
@Service
public class AuditKettenPruefer {

    private final AuditRepository auditRepository;
    private final AntragService antragService;
    private final AuditHmac auditHmac;

    public AuditKettenPruefer(AuditRepository auditRepository, AntragService antragService, AuditHmac auditHmac) {
        this.auditRepository = auditRepository;
        this.antragService = antragService;
        this.auditHmac = auditHmac;
    }

    @Transactional(readOnly = true)
    public KettenPruefungResponse pruefe(UUID antragId, Benutzer benutzer) {
        Antrag antrag = antragService.findeAntrag(antragId, benutzer);
        List<AuditEintrag> eintraege = auditRepository.findByAntragIdOrderByLfdNrAsc(antragId);

        int vorKette = 0;
        int geprueft = 0;
        String vorherHmac = AuditHmac.ANFANG;
        int erwarteteNummer = 1;
        boolean kettenteilBegonnen = false;

        for (AuditEintrag eintrag : eintraege) {
            if (eintrag.getLfdNr() != erwarteteNummer) {
                return fehler(antragId, eintraege, vorKette, geprueft, erwarteteNummer,
                        "Laufende Nummer " + erwarteteNummer + " fehlt (gefunden: " + eintrag.getLfdNr()
                                + "). Ein Eintrag wurde gelöscht oder eingeschoben.");
            }
            if (eintrag.istVorKette()) {
                // Legacy-Einträge stehen nur ganz am Anfang und haben immer einen Vorstatus.
                if (kettenteilBegonnen || eintrag.getVonStatus() == null) {
                    return fehler(antragId, eintraege, vorKette, geprueft, eintrag.getLfdNr(),
                            "Eintrag " + eintrag.getLfdNr() + " ist als 'vor der Kette' markiert, passt aber "
                                    + "nicht in die Reihenfolge.");
                }
                vorKette++;
            } else {
                kettenteilBegonnen = true;
                String erwartet = auditHmac.berechne(antragId, eintrag.getLfdNr(), eintrag.getVonStatus(),
                        eintrag.getNachStatus(), eintrag.getKommentar(), eintrag.getBearbeiter(),
                        eintrag.getZeitpunkt(), vorherHmac);
                if (!auditHmac.gleich(erwartet, eintrag.getHmac())) {
                    return fehler(antragId, eintraege, vorKette, geprueft, eintrag.getLfdNr(),
                            "Der HMAC von Eintrag " + eintrag.getLfdNr() + " stimmt nicht. Der Eintrag oder "
                                    + "einer davor wurde verändert.");
                }
                geprueft++;
                vorherHmac = eintrag.getHmac();
            }
            erwarteteNummer++;
        }

        if (eintraege.isEmpty()) {
            return fehler(antragId, eintraege, 0, 0, 1, "Der Antrag hat keinen Audit-Eintrag.");
        }
        AuditEintrag letzter = eintraege.get(eintraege.size() - 1);
        if (letzter.getNachStatus() != antrag.getStatus()) {
            return fehler(antragId, eintraege, vorKette, geprueft, letzter.getLfdNr() + 1,
                    "Der letzte Eintrag endet im Status " + letzter.getNachStatus() + ", der Antrag steht aber "
                            + "auf " + antrag.getStatus() + ". Einträge am Ende fehlen.");
        }
        return new KettenPruefungResponse(antragId, true, eintraege.size(), vorKette, geprueft, null, null);
    }

    private static KettenPruefungResponse fehler(UUID antragId, List<AuditEintrag> eintraege, int vorKette,
                                                 int geprueft, int abweichung, String grund) {
        return new KettenPruefungResponse(antragId, false, eintraege.size(), vorKette, geprueft, abweichung, grund);
    }
}
