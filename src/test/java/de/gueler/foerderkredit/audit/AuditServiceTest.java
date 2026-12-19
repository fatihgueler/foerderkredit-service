package de.gueler.foerderkredit.audit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import de.gueler.foerderkredit.antrag.AntragAngelegtEvent;
import de.gueler.foerderkredit.antrag.AntragNichtGefundenException;
import de.gueler.foerderkredit.antrag.AntragService;
import de.gueler.foerderkredit.antrag.AntragStatus;
import de.gueler.foerderkredit.sicherheit.Benutzer;
import de.gueler.foerderkredit.sicherheit.TestBenutzer;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class AuditServiceTest {

    private final Benutzer benutzer = TestBenutzer.benutzer(TestBenutzer.revisor());
    private final AuditHmac hmac = new AuditHmac("ein-test-schluessel-mit-mehr-als-32-zeichen");

    @Mock
    private AuditRepository auditRepository;
    @Mock
    private AntragService antragService;

    private AuditService auditService;

    private final UUID antragId = UUID.randomUUID();

    @org.junit.jupiter.api.BeforeEach
    void service() {
        auditService = new AuditService(auditRepository, antragService, hmac);
    }

    private AuditEintrag gespeicherterEintrag() {
        ArgumentCaptor<AuditEintrag> captor = ArgumentCaptor.forClass(AuditEintrag.class);
        verify(auditRepository).save(captor.capture());
        return captor.getValue();
    }

    @Test
    void erstesProtokollBeginntBeiNummerEinsMitAnfangsMarker() {
        when(auditRepository.findFirstByAntragIdOrderByLfdNrDesc(antragId)).thenReturn(Optional.empty());

        auditService.protokolliere(antragId, AntragStatus.EINGEREICHT, AntragStatus.IN_PRUEFUNG, "Start", "m.mueller");

        AuditEintrag eintrag = gespeicherterEintrag();
        assertThat(eintrag.getLfdNr()).isEqualTo(1);
        assertThat(eintrag.getAntragId()).isEqualTo(antragId);
        assertThat(eintrag.getVonStatus()).isEqualTo(AntragStatus.EINGEREICHT);
        assertThat(eintrag.getNachStatus()).isEqualTo(AntragStatus.IN_PRUEFUNG);
        assertThat(eintrag.getKommentar()).isEqualTo("Start");
        assertThat(eintrag.getBearbeiter()).isEqualTo("m.mueller");
        assertThat(eintrag.getZeitpunkt()).isNotNull();
        assertThat(eintrag.istVorKette()).isFalse();
        assertThat(eintrag.getHmac()).isEqualTo(hmac.berechne(antragId, 1, AntragStatus.EINGEREICHT,
                AntragStatus.IN_PRUEFUNG, "Start", "m.mueller", eintrag.getZeitpunkt(), AuditHmac.ANFANG));
    }

    @Test
    void naechstesProtokollVerkettetMitDemVorgaenger() {
        AuditEintrag vorgaenger = new AuditEintrag(antragId, 4, AntragStatus.IN_PRUEFUNG,
                AntragStatus.WARTET_AUF_FREIGABE, null, "a", Instant.parse("2026-11-01T10:00:00Z"), "vorgaenger-hmac");
        when(auditRepository.findFirstByAntragIdOrderByLfdNrDesc(antragId)).thenReturn(Optional.of(vorgaenger));

        auditService.protokolliere(antragId, AntragStatus.WARTET_AUF_FREIGABE, AntragStatus.BEWILLIGT, null, "b");

        AuditEintrag eintrag = gespeicherterEintrag();
        assertThat(eintrag.getLfdNr()).isEqualTo(5);
        assertThat(eintrag.getHmac()).isEqualTo(hmac.berechne(antragId, 5, AntragStatus.WARTET_AUF_FREIGABE,
                AntragStatus.BEWILLIGT, null, "b", eintrag.getZeitpunkt(), "vorgaenger-hmac"));
    }

    @Test
    void ersterEintragNachAltbestandBeginntMitAnfangsMarkerAberFortlaufenderNummer() {
        // Ein Eintrag vor der Kette hat keinen HMAC (null). Die Kette beginnt dann neu mit "ANFANG".
        AuditEintrag alt = org.mockito.Mockito.mock(AuditEintrag.class);
        when(alt.getLfdNr()).thenReturn(2);
        when(alt.getHmac()).thenReturn(null);
        when(auditRepository.findFirstByAntragIdOrderByLfdNrDesc(antragId)).thenReturn(Optional.of(alt));

        auditService.protokolliere(antragId, AntragStatus.IN_PRUEFUNG, AntragStatus.BEWILLIGT, null, "b");

        AuditEintrag eintrag = gespeicherterEintrag();
        assertThat(eintrag.getLfdNr()).isEqualTo(3);
        assertThat(eintrag.getHmac()).isEqualTo(hmac.berechne(antragId, 3, AntragStatus.IN_PRUEFUNG,
                AntragStatus.BEWILLIGT, null, "b", eintrag.getZeitpunkt(), AuditHmac.ANFANG));
    }

    @Test
    void antragAngelegtErzeugtErstenEintragOhneVorstatus() {
        when(auditRepository.findFirstByAntragIdOrderByLfdNrDesc(antragId)).thenReturn(Optional.empty());

        auditService.beiAntragAngelegt(new AntragAngelegtEvent(antragId, "berater-nord"));

        AuditEintrag eintrag = gespeicherterEintrag();
        assertThat(eintrag.getLfdNr()).isEqualTo(1);
        assertThat(eintrag.getVonStatus()).isNull();
        assertThat(eintrag.getNachStatus()).isEqualTo(AntragStatus.EINGEREICHT);
        assertThat(eintrag.getBearbeiter()).isEqualTo("berater-nord");
    }

    @Test
    void liefertHistorieAlsDtoInDerReihenfolgeDesRepositorys() {
        AuditEintrag erster = new AuditEintrag(antragId, 1, AntragStatus.EINGEREICHT, AntragStatus.IN_PRUEFUNG,
                null, "a", Instant.parse("2026-11-01T10:00:00Z"), "h1");
        AuditEintrag zweiter = new AuditEintrag(antragId, 2, AntragStatus.IN_PRUEFUNG, AntragStatus.BEWILLIGT,
                null, "b", Instant.parse("2026-11-01T11:00:00Z"), "h2");
        when(auditRepository.findByAntragIdOrderByLfdNrAsc(antragId)).thenReturn(List.of(erster, zweiter));

        List<AuditEintragResponse> historie = auditService.historie(antragId, benutzer);

        assertThat(historie).extracting(AuditEintragResponse::nachStatus)
                .containsExactly(AntragStatus.IN_PRUEFUNG, AntragStatus.BEWILLIGT);
        assertThat(historie).extracting(AuditEintragResponse::lfdNr).containsExactly(1, 2);
    }

    @Test
    void liefertNichtGefundenStattLeererHistorieBeiUnbekanntemAntrag() {
        when(antragService.findeAntrag(antragId, benutzer)).thenThrow(new AntragNichtGefundenException(antragId));

        assertThatThrownBy(() -> auditService.historie(antragId, benutzer))
                .isInstanceOf(AntragNichtGefundenException.class);
        verifyNoInteractions(auditRepository);
    }

    @Test
    void hatGeprueftFragtDasRepositoryNachDenPruefStatus() {
        when(auditRepository.existsByAntragIdAndBearbeiterAndNachStatusIn(any(), any(), any())).thenReturn(true);

        assertThat(auditService.hatGeprueft(antragId, "x")).isTrue();

        @SuppressWarnings("unchecked")
        ArgumentCaptor<java.util.Collection<AntragStatus>> status = ArgumentCaptor.forClass(java.util.Collection.class);
        verify(auditRepository).existsByAntragIdAndBearbeiterAndNachStatusIn(any(), any(), status.capture());
        assertThat(status.getValue()).containsExactlyInAnyOrder(AntragStatus.IN_PRUEFUNG, AntragStatus.RUECKFRAGE,
                AntragStatus.WARTET_AUF_FREIGABE);
    }
}
