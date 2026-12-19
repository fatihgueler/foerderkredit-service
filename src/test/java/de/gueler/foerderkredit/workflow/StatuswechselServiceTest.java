package de.gueler.foerderkredit.workflow;

import de.gueler.foerderkredit.sicherheit.KeineBerechtigungException;
import de.gueler.foerderkredit.antrag.UngueltigerIfMatchException;
import de.gueler.foerderkredit.antrag.VorbedingungFehltException;
import de.gueler.foerderkredit.antrag.VeralteteVersionException;
import de.gueler.foerderkredit.sicherheit.TestBenutzer;
import de.gueler.foerderkredit.sicherheit.Benutzer;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import de.gueler.foerderkredit.antrag.Antrag;
import de.gueler.foerderkredit.antrag.AntragNichtGefundenException;
import de.gueler.foerderkredit.antrag.AntragResponse;
import de.gueler.foerderkredit.antrag.AntragService;
import de.gueler.foerderkredit.antrag.AntragStatus;
import de.gueler.foerderkredit.antrag.AntragTestdaten;
import de.gueler.foerderkredit.audit.AuditService;
import de.gueler.foerderkredit.regeln.FoerderpruefungService;
import de.gueler.foerderkredit.regeln.PruefungsErgebnis;
import de.gueler.foerderkredit.regeln.RegelErgebnis;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class StatuswechselServiceTest {

    @Mock
    private AntragService antragService;
    @Mock
    private FoerderpruefungService foerderpruefungService;
    @Mock
    private AuditService auditService;

    @InjectMocks
    private StatuswechselService statuswechselService;

    /** Ein neuer, noch nicht gespeicherter Antrag hat die Version 0, also das ETag "0". */
    private static final String IF_MATCH = "\"0\"";

    private final Benutzer sachbearbeiter = TestBenutzer.benutzer(TestBenutzer.sachbearbeiter());
    private final Benutzer freigeber = TestBenutzer.benutzer(TestBenutzer.freigeber());
    private final Benutzer berater = TestBenutzer.benutzer(TestBenutzer.berater("hausbank-nord"));
    private final UUID antragId = UUID.randomUUID();
    private Antrag antrag;

    @BeforeEach
    void antragImStatusEingereicht() {
        antrag = AntragTestdaten.gueltig().baue();
    }

    @Test
    void wechseltErlaubtenStatusUndSchreibtAuditEintrag() {
        when(antragService.findeAntrag(eq(antragId), any(Benutzer.class))).thenReturn(antrag);

        AntragResponse antwort = statuswechselService.wechsleStatus(antragId,
                new StatuswechselRequest(AntragStatus.IN_PRUEFUNG, "Unterlagen vollständig"), IF_MATCH, sachbearbeiter);

        assertThat(antwort.status()).isEqualTo(AntragStatus.IN_PRUEFUNG);
        assertThat(antrag.getStatus()).isEqualTo(AntragStatus.IN_PRUEFUNG);
        verify(auditService).protokolliere(antragId, AntragStatus.EINGEREICHT, AntragStatus.IN_PRUEFUNG,
                "Unterlagen vollständig", "sachbearbeiter");
        // Für andere Status als BEWILLIGT wird keine Förderprüfung gebraucht.
        verifyNoInteractions(foerderpruefungService);
    }

    @Test
    void lehntVerbotenenUebergangAbOhneStatusZuAendernOderZuProtokollieren() {
        when(antragService.findeAntrag(eq(antragId), any(Benutzer.class))).thenReturn(antrag);

        assertThatThrownBy(() -> statuswechselService.wechsleStatus(antragId,
                new StatuswechselRequest(AntragStatus.BEWILLIGT, null), IF_MATCH, freigeber))
                .isInstanceOf(UngueltigerStatuswechselException.class)
                .hasMessage("Ein Wechsel von EINGEREICHT nach BEWILLIGT ist nicht erlaubt.");

        assertThat(antrag.getStatus()).isEqualTo(AntragStatus.EINGEREICHT);
        verifyNoInteractions(auditService);
    }

    @Test
    void meldetFinalenStatusMitEigenerFehlermeldung() {
        antrag.wechsleStatus(AntragStatus.ZURUECKGEZOGEN);
        when(antragService.findeAntrag(eq(antragId), any(Benutzer.class))).thenReturn(antrag);

        assertThatThrownBy(() -> statuswechselService.wechsleStatus(antragId,
                new StatuswechselRequest(AntragStatus.IN_PRUEFUNG, null), IF_MATCH, sachbearbeiter))
                .isInstanceOf(UngueltigerStatuswechselException.class)
                .hasMessageContaining("finalen Status ZURUECKGEZOGEN");
    }

    @Test
    void bewilligtNurWennAntragFoerderfaehigIst() {
        antrag.wechsleStatus(AntragStatus.WARTET_AUF_FREIGABE);
        when(antragService.findeAntrag(eq(antragId), any(Benutzer.class))).thenReturn(antrag);
        when(foerderpruefungService.pruefe(antrag)).thenReturn(new PruefungsErgebnis(antragId, true,
                List.of(RegelErgebnis.erfuellt("Kreditbetrag", "ok"))));

        AntragResponse antwort = statuswechselService.wechsleStatus(antragId,
                new StatuswechselRequest(AntragStatus.BEWILLIGT, "Alles in Ordnung"), IF_MATCH, freigeber);

        assertThat(antwort.status()).isEqualTo(AntragStatus.BEWILLIGT);
        verify(auditService).protokolliere(antragId, AntragStatus.WARTET_AUF_FREIGABE, AntragStatus.BEWILLIGT,
                "Alles in Ordnung", "freigeber");
    }

    @Test
    void lehntBewilligungAbWennAntragNichtFoerderfaehigIst() {
        antrag.wechsleStatus(AntragStatus.WARTET_AUF_FREIGABE);
        when(antragService.findeAntrag(eq(antragId), any(Benutzer.class))).thenReturn(antrag);
        when(foerderpruefungService.pruefe(antrag)).thenReturn(new PruefungsErgebnis(antragId, false, List.of(
                RegelErgebnis.erfuellt("Kreditbetrag", "ok"),
                RegelErgebnis.nichtErfuellt("Standort", "Der Sitz liegt in BAYERN."))));

        assertThatThrownBy(() -> statuswechselService.wechsleStatus(antragId,
                new StatuswechselRequest(AntragStatus.BEWILLIGT, null), IF_MATCH, freigeber))
                .isInstanceOfSatisfying(NichtFoerderfaehigException.class, ex ->
                        assertThat(ex.getNichtErfuellteRegeln())
                                .extracting(RegelErgebnis::regelName)
                                .containsExactly("Standort"));

        assertThat(antrag.getStatus()).isEqualTo(AntragStatus.WARTET_AUF_FREIGABE);
        verify(auditService, never()).protokolliere(any(), any(), any(), any(), anyString());
    }

    @Test
    void reichtNichtGefundenWeiterWennAntragUnbekanntIst() {
        when(antragService.findeAntrag(eq(antragId), any(Benutzer.class))).thenThrow(new AntragNichtGefundenException(antragId));

        assertThatThrownBy(() -> statuswechselService.wechsleStatus(antragId,
                new StatuswechselRequest(AntragStatus.IN_PRUEFUNG, null), IF_MATCH, sachbearbeiter))
                .isInstanceOf(AntragNichtGefundenException.class);
        verifyNoInteractions(auditService);
    }

    // ---- Neu in M8: Bearbeiter aus dem Token, Rollen je Zielstatus, ETag/If-Match ----

    @Test
    void protokolliertDenAngemeldetenBenutzerAlsBearbeiter() {
        when(antragService.findeAntrag(eq(antragId), any(Benutzer.class))).thenReturn(antrag);

        statuswechselService.wechsleStatus(antragId,
                new StatuswechselRequest(AntragStatus.IN_PRUEFUNG, null), IF_MATCH, sachbearbeiter);

        verify(auditService).protokolliere(antragId, AntragStatus.EINGEREICHT, AntragStatus.IN_PRUEFUNG,
                null, "sachbearbeiter");
    }

    @Test
    void lehntZielstatusAbFuerDenDieRolleKeineBerechtigungHat() {
        when(antragService.findeAntrag(eq(antragId), any(Benutzer.class))).thenReturn(antrag);

        // Ein Hausbank-Berater darf einen Antrag nicht in Prüfung nehmen.
        assertThatThrownBy(() -> statuswechselService.wechsleStatus(antragId,
                new StatuswechselRequest(AntragStatus.IN_PRUEFUNG, null), IF_MATCH, berater))
                .isInstanceOf(KeineBerechtigungException.class);

        assertThat(antrag.getStatus()).isEqualTo(AntragStatus.EINGEREICHT);
        verifyNoInteractions(auditService);
    }

    @Test
    void erlaubtBewilligungNurDemFreigeber() {
        antrag.wechsleStatus(AntragStatus.IN_PRUEFUNG);
        when(antragService.findeAntrag(eq(antragId), any(Benutzer.class))).thenReturn(antrag);

        assertThatThrownBy(() -> statuswechselService.wechsleStatus(antragId,
                new StatuswechselRequest(AntragStatus.BEWILLIGT, null), IF_MATCH, sachbearbeiter))
                .isInstanceOf(KeineBerechtigungException.class);

        assertThat(antrag.getStatus()).isEqualTo(AntragStatus.IN_PRUEFUNG);
        verifyNoInteractions(foerderpruefungService, auditService);
    }

    @Test
    void verlangtIfMatchBeiAenderung() {
        when(antragService.findeAntrag(eq(antragId), any(Benutzer.class))).thenReturn(antrag);

        assertThatThrownBy(() -> statuswechselService.wechsleStatus(antragId,
                new StatuswechselRequest(AntragStatus.IN_PRUEFUNG, null), null, sachbearbeiter))
                .isInstanceOf(VorbedingungFehltException.class);

        assertThat(antrag.getStatus()).isEqualTo(AntragStatus.EINGEREICHT);
        verifyNoInteractions(auditService);
    }

    @Test
    void lehntVeraltetesIfMatchAb() {
        when(antragService.findeAntrag(eq(antragId), any(Benutzer.class))).thenReturn(antrag);

        assertThatThrownBy(() -> statuswechselService.wechsleStatus(antragId,
                new StatuswechselRequest(AntragStatus.IN_PRUEFUNG, null), "\"7\"", sachbearbeiter))
                .isInstanceOf(VeralteteVersionException.class);

        assertThat(antrag.getStatus()).isEqualTo(AntragStatus.EINGEREICHT);
        verifyNoInteractions(auditService);
    }

    @Test
    void lehntUngueltigesIfMatchAb() {
        when(antragService.findeAntrag(eq(antragId), any(Benutzer.class))).thenReturn(antrag);

        assertThatThrownBy(() -> statuswechselService.wechsleStatus(antragId,
                new StatuswechselRequest(AntragStatus.IN_PRUEFUNG, null), "0", sachbearbeiter))
                .isInstanceOf(UngueltigerIfMatchException.class);
    }

    // ---------- Vier-Augen-Prinzip ----------

    @Test
    void lehntFreigabeAbWennDerBenutzerSelbstGeprueftHat() {
        antrag.wechsleStatus(AntragStatus.WARTET_AUF_FREIGABE);
        when(antragService.findeAntrag(eq(antragId), any(Benutzer.class))).thenReturn(antrag);
        when(auditService.hatGeprueft(antragId, "sachbearbeiter-freigeber")).thenReturn(true);
        Benutzer beides = TestBenutzer.benutzer(TestBenutzer.sachbearbeiterUndFreigeber());

        assertThatThrownBy(() -> statuswechselService.wechsleStatus(antragId,
                new StatuswechselRequest(AntragStatus.BEWILLIGT, null), IF_MATCH, beides))
                .isInstanceOf(KeineBerechtigungException.class)
                .hasMessageContaining("Vier-Augen-Prinzip");

        assertThat(antrag.getStatus()).isEqualTo(AntragStatus.WARTET_AUF_FREIGABE);
        verifyNoInteractions(foerderpruefungService);
        verify(auditService, never()).protokolliere(any(), any(), any(), any(), anyString());
    }

    @Test
    void erlaubtFreigabeDurchAnderePersonAuchWennSieBeideRollenHat() {
        antrag.wechsleStatus(AntragStatus.WARTET_AUF_FREIGABE);
        when(antragService.findeAntrag(eq(antragId), any(Benutzer.class))).thenReturn(antrag);
        when(auditService.hatGeprueft(antragId, "sachbearbeiter-freigeber")).thenReturn(false);
        when(foerderpruefungService.pruefe(antrag)).thenReturn(new PruefungsErgebnis(antragId, true,
                List.of(RegelErgebnis.erfuellt("Kreditbetrag", "ok"))));
        Benutzer beides = TestBenutzer.benutzer(TestBenutzer.sachbearbeiterUndFreigeber());

        AntragResponse antwort = statuswechselService.wechsleStatus(antragId,
                new StatuswechselRequest(AntragStatus.BEWILLIGT, null), IF_MATCH, beides);

        assertThat(antwort.status()).isEqualTo(AntragStatus.BEWILLIGT);
    }

    @Test
    void sachbearbeiterDarfZurFreigabeWeitergebenAberFreigeberNicht() {
        antrag.wechsleStatus(AntragStatus.IN_PRUEFUNG);
        when(antragService.findeAntrag(eq(antragId), any(Benutzer.class))).thenReturn(antrag);

        assertThatThrownBy(() -> statuswechselService.wechsleStatus(antragId,
                new StatuswechselRequest(AntragStatus.WARTET_AUF_FREIGABE, null), IF_MATCH, freigeber))
                .isInstanceOf(KeineBerechtigungException.class);

        AntragResponse antwort = statuswechselService.wechsleStatus(antragId,
                new StatuswechselRequest(AntragStatus.WARTET_AUF_FREIGABE, "Prüfung abgeschlossen"),
                IF_MATCH, sachbearbeiter);
        assertThat(antwort.status()).isEqualTo(AntragStatus.WARTET_AUF_FREIGABE);
    }
}
