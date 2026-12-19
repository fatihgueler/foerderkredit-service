package de.gueler.foerderkredit.audit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

import de.gueler.foerderkredit.antrag.Antrag;
import de.gueler.foerderkredit.antrag.AntragService;
import de.gueler.foerderkredit.antrag.AntragStatus;
import de.gueler.foerderkredit.antrag.AntragTestdaten;
import de.gueler.foerderkredit.sicherheit.Benutzer;
import de.gueler.foerderkredit.sicherheit.TestBenutzer;
import java.lang.reflect.Field;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/** Prüft die Kettenprüfung mit selbst gebauten Ketten: gültig, und je eine Manipulation pro Test. */
@ExtendWith(MockitoExtension.class)
class AuditKettenPrueferTest {

    private final AuditHmac hmac = new AuditHmac("ein-test-schluessel-mit-mehr-als-32-zeichen");
    private final Benutzer revisor = TestBenutzer.benutzer(TestBenutzer.revisor());
    private final UUID id = UUID.randomUUID();
    private final Instant start = Instant.parse("2026-11-01T10:00:00Z");

    @Mock
    private AuditRepository repository;
    @Mock
    private AntragService antragService;

    private AuditKettenPruefer pruefer;
    private Antrag antrag;

    @BeforeEach
    void vorbereiten() {
        pruefer = new AuditKettenPruefer(repository, antragService, hmac);
        antrag = AntragTestdaten.gueltig().baue();
        antrag.wechsleStatus(AntragStatus.WARTET_AUF_FREIGABE);
        when(antragService.findeAntrag(id, revisor)).thenReturn(antrag);
    }

    /** Baut eine gültige Kette: angelegt, in Prüfung, wartet auf Freigabe. */
    private List<AuditEintrag> gueltigeKette() {
        List<AuditEintrag> kette = new ArrayList<>();
        String vorher = AuditHmac.ANFANG;
        AntragStatus[][] schritte = {
                {null, AntragStatus.EINGEREICHT}, {AntragStatus.EINGEREICHT, AntragStatus.IN_PRUEFUNG},
                {AntragStatus.IN_PRUEFUNG, AntragStatus.WARTET_AUF_FREIGABE}};
        for (int i = 0; i < schritte.length; i++) {
            Instant zeit = start.plusSeconds(i * 60L);
            String h = hmac.berechne(id, i + 1, schritte[i][0], schritte[i][1], "k" + i, "bearbeiter", zeit, vorher);
            kette.add(new AuditEintrag(id, i + 1, schritte[i][0], schritte[i][1], "k" + i, "bearbeiter", zeit, h));
            vorher = h;
        }
        return kette;
    }

    private KettenPruefungResponse pruefeMit(List<AuditEintrag> eintraege) {
        when(repository.findByAntragIdOrderByLfdNrAsc(id)).thenReturn(eintraege);
        return pruefer.pruefe(id, revisor);
    }

    private static void setze(Object ziel, String feld, Object wert) throws Exception {
        Field f = ziel.getClass().getDeclaredField(feld);
        f.setAccessible(true);
        f.set(ziel, wert);
    }

    @Test
    void akzeptiertEineUnveraenderteKette() {
        KettenPruefungResponse antwort = pruefeMit(gueltigeKette());

        assertThat(antwort.gueltig()).isTrue();
        assertThat(antwort.geprueft()).isEqualTo(3);
        assertThat(antwort.davonVorKette()).isZero();
        assertThat(antwort.ersteAbweichung()).isNull();
    }

    @Test
    void erkenntVeraendertenBearbeiter() throws Exception {
        List<AuditEintrag> kette = gueltigeKette();
        setze(kette.get(1), "bearbeiter", "jemand.anderes");

        KettenPruefungResponse antwort = pruefeMit(kette);

        assertThat(antwort.gueltig()).isFalse();
        assertThat(antwort.ersteAbweichung()).isEqualTo(2);
        assertThat(antwort.geprueft()).isEqualTo(1);
    }

    @Test
    void erkenntVeraendertenZeitpunktStatusUndKommentar() throws Exception {
        for (String feld : new String[] {"zeitpunkt", "nachStatus", "kommentar"}) {
            List<AuditEintrag> kette = gueltigeKette();
            Object neu = switch (feld) {
                case "zeitpunkt" -> start.plusSeconds(5);
                case "nachStatus" -> AntragStatus.RUECKFRAGE;
                default -> "nachträglich geändert";
            };
            setze(kette.get(0), feld, neu);

            assertThat(pruefeMit(kette).ersteAbweichung()).as(feld).isEqualTo(1);
            org.mockito.Mockito.reset(repository);
        }
    }

    @Test
    void erkenntGeloeschtenEintragInDerMitte() {
        List<AuditEintrag> kette = gueltigeKette();
        kette.remove(1);

        KettenPruefungResponse antwort = pruefeMit(kette);

        assertThat(antwort.gueltig()).isFalse();
        assertThat(antwort.ersteAbweichung()).isEqualTo(2);
        assertThat(antwort.grund()).contains("fehlt");
    }

    @Test
    void erkenntVertauschteEintraege() {
        List<AuditEintrag> kette = gueltigeKette();
        AuditEintrag zweiter = kette.get(1);
        kette.set(1, kette.get(2));
        kette.set(2, zweiter);

        assertThat(pruefeMit(kette).gueltig()).isFalse();
    }

    @Test
    void erkenntAbgeschnittenesEndeAnhandDesAntragsstatus() {
        List<AuditEintrag> kette = gueltigeKette();
        kette.remove(2);   // letzter Eintrag fehlt; der Antrag steht aber auf WARTET_AUF_FREIGABE

        KettenPruefungResponse antwort = pruefeMit(kette);

        assertThat(antwort.gueltig()).isFalse();
        assertThat(antwort.grund()).contains("Einträge am Ende fehlen");
    }

    @Test
    void erkenntEingeschobenenEintragMitFalschemHmac() {
        List<AuditEintrag> kette = gueltigeKette();
        AuditEintrag gefaelscht = new AuditEintrag(id, 3, AntragStatus.IN_PRUEFUNG, AntragStatus.WARTET_AUF_FREIGABE,
                null, "angreifer", start.plusSeconds(120), "0".repeat(64));
        kette.set(2, gefaelscht);

        assertThat(pruefeMit(kette).ersteAbweichung()).isEqualTo(3);
    }

    @Test
    void meldetAntragOhneJedenEintrag() {
        KettenPruefungResponse antwort = pruefeMit(List.of());

        assertThat(antwort.gueltig()).isFalse();
        assertThat(antwort.grund()).contains("keinen Audit-Eintrag");
    }

    @Test
    void zaehltEintraegeVorDerKetteUndPrueftNurDenRest() throws Exception {
        // Zwei Altbestand-Einträge (kein HMAC), danach beginnt die Kette mit dem Anfangs-Marker.
        AuditEintrag alt1 = new AuditEintrag(id, 1, AntragStatus.EINGEREICHT, AntragStatus.IN_PRUEFUNG, null, "alt",
                start, null);
        setze(alt1, "vorKette", true);
        AuditEintrag alt2 = new AuditEintrag(id, 2, AntragStatus.IN_PRUEFUNG, AntragStatus.WARTET_AUF_FREIGABE,
                null, "alt", start.plusSeconds(1), null);
        setze(alt2, "vorKette", true);
        String h = hmac.berechne(id, 3, AntragStatus.WARTET_AUF_FREIGABE, AntragStatus.WARTET_AUF_FREIGABE, "neu",
                "x", start.plusSeconds(60), AuditHmac.ANFANG);
        AuditEintrag neu = new AuditEintrag(id, 3, AntragStatus.WARTET_AUF_FREIGABE, AntragStatus.WARTET_AUF_FREIGABE,
                "neu", "x", start.plusSeconds(60), h);

        KettenPruefungResponse antwort = pruefeMit(List.of(alt1, alt2, neu));

        assertThat(antwort.gueltig()).isTrue();
        assertThat(antwort.davonVorKette()).isEqualTo(2);
        assertThat(antwort.geprueft()).isEqualTo(1);
    }

    @Test
    void lehntVorKetteMarkierungMittenInDerKetteAb() throws Exception {
        List<AuditEintrag> kette = gueltigeKette();
        // Ein Angreifer markiert einen mittleren Eintrag als "vor der Kette", um die Prüfung zu umgehen.
        setze(kette.get(1), "vorKette", true);
        setze(kette.get(1), "hmac", null);

        KettenPruefungResponse antwort = pruefeMit(kette);

        assertThat(antwort.gueltig()).isFalse();
        assertThat(antwort.grund()).contains("vor der Kette");
    }

    @Test
    void lehntVorKetteMarkierungBeimErstenEintragOhneVorstatusAb() throws Exception {
        List<AuditEintrag> kette = gueltigeKette();
        setze(kette.get(0), "vorKette", true);   // Eintrag 1 ist der Anlege-Eintrag (von = null)

        assertThat(pruefeMit(kette).gueltig()).isFalse();
    }
}
