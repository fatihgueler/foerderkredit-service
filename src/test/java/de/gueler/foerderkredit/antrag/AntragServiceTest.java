package de.gueler.foerderkredit.antrag;

import de.gueler.foerderkredit.sicherheit.KeineBerechtigungException;
import de.gueler.foerderkredit.sicherheit.TestBenutzer;
import de.gueler.foerderkredit.sicherheit.Benutzer;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import de.gueler.foerderkredit.programm.Foerderprogramm;
import de.gueler.foerderkredit.programm.FoerderprogrammService;
import de.gueler.foerderkredit.programm.ProgrammGrenzeVerletztException;
import de.gueler.foerderkredit.programm.UnbekanntesFoerderprogrammException;
import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;

/** Unit-Test ohne Spring und ohne Datenbank: das Repository ist ein Mockito-Mock. */
@ExtendWith(MockitoExtension.class)
class AntragServiceTest {

    @Mock
    private AntragRepository antragRepository;

    @Mock
    private FoerderprogrammService foerderprogrammService;
    @Mock
    private ApplicationEventPublisher ereignisse;

    @Mock
    private de.gueler.foerderkredit.iban.IbanSchutz ibanSchutz;
    @Mock
    private de.gueler.foerderkredit.idempotenz.IdempotenzService idempotenzService;
    @InjectMocks
    private AntragService antragService;

    private static final Foerderprogramm ENERGIE = new Foerderprogramm("ENERGIE_SANIERUNG",
            "Energetische Sanierung (fiktiv)", new BigDecimal("2.100"), new BigDecimal("500000.00"), 5, 20);

    private final Benutzer berater = TestBenutzer.benutzer(TestBenutzer.berater("hausbank-nord"));
    private final Benutzer sachbearbeiter = TestBenutzer.benutzer(TestBenutzer.sachbearbeiter());

    @Test
    void legtNeuenAntragImStatusEingereichtAn() {
        when(foerderprogrammService.finde("ENERGIE_SANIERUNG")).thenReturn(ENERGIE);
        // Das Repository gibt einfach das übergebene Objekt zurück.
        when(antragRepository.save(any(Antrag.class))).thenAnswer(aufruf -> aufruf.getArgument(0));

        AntragResponse antwort = antragService.anlegen(AntragTestdaten.gueltig().baueRequest(), berater);

        assertThat(antwort.status()).isEqualTo(AntragStatus.EINGEREICHT);
        assertThat(antwort.kreditbetrag()).isEqualByComparingTo(new BigDecimal("100000.00"));
        assertThat(antwort.erstelltAm()).isNotNull();
        assertThat(antwort.geaendertAm()).isEqualTo(antwort.erstelltAm());
    }

    @Test
    void wirftNichtGefundenWennIdUnbekanntIst() {
        UUID unbekannt = UUID.randomUUID();
        when(antragRepository.findById(unbekannt)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> antragService.lade(unbekannt, sachbearbeiter))
                .isInstanceOf(AntragNichtGefundenException.class)
                .hasMessageContaining(unbekannt.toString());
    }

    @Test
    void suchtNurNachStatusWennStatusAngegebenIst() {
        Pageable pageable = PageRequest.of(0, 20);
        Page<Antrag> seite = new PageImpl<>(List.of(AntragTestdaten.gueltig().baue()), pageable, 1);
        when(antragRepository.findByStatus(AntragStatus.EINGEREICHT, pageable)).thenReturn(seite);

        AntragSeiteResponse antwort = antragService.suche(AntragStatus.EINGEREICHT, pageable, sachbearbeiter);

        assertThat(antwort.inhalt()).hasSize(1);
        assertThat(antwort.gesamtAnzahl()).isEqualTo(1);
        verify(antragRepository, never()).findAll(any(Pageable.class));
    }

    @Test
    void liefertAlleAntraegeWennKeinStatusAngegebenIst() {
        Pageable pageable = PageRequest.of(0, 20);
        when(antragRepository.findAll(pageable)).thenReturn(Page.empty(pageable));

        AntragSeiteResponse antwort = antragService.suche(null, pageable, sachbearbeiter);

        assertThat(antwort.inhalt()).isEmpty();
        verify(antragRepository, never()).findByStatus(any(), any());
    }

    // ---- Mandantentrennung und Hausbank aus dem Token (neu in M8) ----

    @Test
    void uebernimmtDieHausbankAusDemTokenUndNichtAusDemRequest() {
        when(foerderprogrammService.finde("ENERGIE_SANIERUNG")).thenReturn(ENERGIE);
        when(antragRepository.save(any(Antrag.class))).thenAnswer(aufruf -> aufruf.getArgument(0));

        AntragResponse antwort = antragService.anlegen(AntragTestdaten.gueltig().baueRequest(), berater);

        assertThat(antwort.hausbankId()).isEqualTo("hausbank-nord");
    }

    // ---- Förderprogramme (neu in M9) ----

    @Test
    void uebernimmtDenZinssatzAusDemProgrammUndFriertIhnEin() {
        when(foerderprogrammService.finde("ENERGIE_SANIERUNG")).thenReturn(ENERGIE);
        when(antragRepository.save(any(Antrag.class))).thenAnswer(aufruf -> aufruf.getArgument(0));

        AntragResponse antwort = antragService.anlegen(AntragTestdaten.gueltig().baueRequest(), berater);

        assertThat(antwort.sollzinsProzent()).isEqualByComparingTo("2.100");
        assertThat(antwort.foerderprogramm()).isEqualTo("ENERGIE_SANIERUNG");
    }

    @Test
    void lehntUnbekanntesProgrammAbOhneZuSpeichern() {
        when(foerderprogrammService.finde("GIBT_ES_NICHT")).thenThrow(new UnbekanntesFoerderprogrammException("GIBT_ES_NICHT"));

        assertThatThrownBy(() -> antragService.anlegen(
                AntragTestdaten.gueltig().mitFoerderprogramm("GIBT_ES_NICHT").baueRequest(), berater))
                .isInstanceOf(UnbekanntesFoerderprogrammException.class);
        verify(antragRepository, never()).save(any());
    }

    @Test
    void lehntBetragUeberDemHoechstbetragDesProgrammsAb() {
        when(foerderprogrammService.finde("ENERGIE_SANIERUNG")).thenReturn(ENERGIE);

        assertThatThrownBy(() -> antragService.anlegen(
                AntragTestdaten.gueltig().mitKreditbetrag("500000.01").baueRequest(), berater))
                .isInstanceOfSatisfying(ProgrammGrenzeVerletztException.class,
                        ex -> assertThat(ex.getVerstoesse()).singleElement().asString().contains("Höchstbetrag"));
        verify(antragRepository, never()).save(any());
    }

    @Test
    void akzeptiertGenauDenHoechstbetragUndDieLaufzeitgrenzen() {
        when(foerderprogrammService.finde("ENERGIE_SANIERUNG")).thenReturn(ENERGIE);
        when(antragRepository.save(any(Antrag.class))).thenAnswer(aufruf -> aufruf.getArgument(0));

        assertThat(antragService.anlegen(AntragTestdaten.gueltig().mitKreditbetrag("500000.00")
                .mitLaufzeitJahre(5).baueRequest(), berater).kreditbetrag()).isEqualByComparingTo("500000.00");
        assertThat(antragService.anlegen(AntragTestdaten.gueltig().mitLaufzeitJahre(20)
                .baueRequest(), berater).laufzeitJahre()).isEqualTo(20);
    }

    @Test
    void lehntLaufzeitAusserhalbDesProgrammsAbUndMeldetAlleVerstoesse() {
        when(foerderprogrammService.finde("ENERGIE_SANIERUNG")).thenReturn(ENERGIE);

        assertThatThrownBy(() -> antragService.anlegen(AntragTestdaten.gueltig().mitKreditbetrag("600000.00")
                .mitLaufzeitJahre(4).baueRequest(), berater))
                .isInstanceOfSatisfying(ProgrammGrenzeVerletztException.class,
                        ex -> assertThat(ex.getVerstoesse()).hasSize(2));
    }

    @Test
    void lehntAnlegenOhneHausbankImTokenAb() {
        Benutzer ohneHausbank = TestBenutzer.benutzer(TestBenutzer.freigeber());

        assertThatThrownBy(() -> antragService.anlegen(AntragTestdaten.gueltig().baueRequest(), ohneHausbank))
                .isInstanceOf(KeineBerechtigungException.class);
        verify(antragRepository, never()).save(any());
    }

    @Test
    void berichtetFremdenAntragAlsNichtGefundenStattAlsVerboten() {
        Antrag fremder = AntragTestdaten.gueltig().mitHausbank("hausbank-sued").baue();
        UUID id = UUID.randomUUID();
        when(antragRepository.findById(id)).thenReturn(Optional.of(fremder));

        assertThatThrownBy(() -> antragService.findeAntrag(id, berater))
                .isInstanceOf(AntragNichtGefundenException.class);
    }

    @Test
    void foerderbankSiehtAntraegeAllerHausbanken() {
        Antrag fremder = AntragTestdaten.gueltig().mitHausbank("hausbank-sued").baue();
        UUID id = UUID.randomUUID();
        when(antragRepository.findById(id)).thenReturn(Optional.of(fremder));

        assertThat(antragService.findeAntrag(id, sachbearbeiter)).isSameAs(fremder);
    }

    @Test
    void beraterSuchtNurInDerEigenenHausbank() {
        Pageable pageable = PageRequest.of(0, 20);
        when(antragRepository.findByHausbankId("hausbank-nord", pageable)).thenReturn(Page.empty(pageable));

        antragService.suche(null, pageable, berater);

        verify(antragRepository).findByHausbankId("hausbank-nord", pageable);
        verify(antragRepository, never()).findAll(any(Pageable.class));
    }

    @Test
    void beraterSuchtMitStatusNurInDerEigenenHausbank() {
        Pageable pageable = PageRequest.of(0, 20);
        when(antragRepository.findByHausbankIdAndStatus("hausbank-nord", AntragStatus.EINGEREICHT, pageable))
                .thenReturn(Page.empty(pageable));

        antragService.suche(AntragStatus.EINGEREICHT, pageable, berater);

        verify(antragRepository).findByHausbankIdAndStatus("hausbank-nord", AntragStatus.EINGEREICHT, pageable);
        verify(antragRepository, never()).findByStatus(any(), any());
    }
}
