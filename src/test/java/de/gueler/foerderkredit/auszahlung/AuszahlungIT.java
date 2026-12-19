package de.gueler.foerderkredit.auszahlung;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import de.gueler.foerderkredit.sicherheit.BenutzerAuthentication;
import de.gueler.foerderkredit.sicherheit.TestBenutzer;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

/**
 * Auszahlung und Transactional Outbox gegen eine echte PostgreSQL 16.
 * Pflichttest M10: 20 gleichzeitige Auszahlungen mit demselben Idempotency-Key ergeben genau EINE Auszahlung.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers(disabledWithoutDocker = true)
class AuszahlungIT {

    private static final int ANZAHL = 20;

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    @DynamicPropertySource
    static void datenbankEinstellungen(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
    }

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private OutboxVerarbeiter verarbeiter;
    @Autowired
    private SimulierterZahlungsdienst zahlungsdienst;

    @BeforeEach
    void zuruecksetzen() {
        zahlungsdienst.zuruecksetzen();
        // Nachrichten aus anderen Tests dürfen diesen Test nicht beeinflussen.
        jdbc.update("UPDATE outbox_nachricht SET status = 'VERARBEITET' WHERE status = 'OFFEN'");
    }

    private MvcResult fordereAn(String antragId, String key, BenutzerAuthentication wer) throws Exception {
        var anfrage = post("/api/antraege/{id}/auszahlung", antragId).with(authentication(wer));
        if (key != null) {
            anfrage.header("Idempotency-Key", key);
        }
        return mockMvc.perform(anfrage).andReturn();
    }

    private int anzahl(String tabelleMitWhere, Object... args) {
        return jdbc.queryForObject("SELECT count(*) FROM " + tabelleMitWhere, Integer.class, args);
    }

    // ---------- Pflichttest ----------

    @Test
    void zwanzigGleichzeitigeAuszahlungenMitGleichemSchluesselErgebenGenauEineAuszahlung() throws Exception {
        String antragId = BewilligterAntrag.legeAn(mockMvc, BewilligterAntrag.BEISPIEL_IBAN);
        String key = UUID.randomUUID().toString();

        ExecutorService pool = Executors.newFixedThreadPool(ANZAHL);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<MvcResult>> ergebnisse = new ArrayList<>();
        for (int i = 0; i < ANZAHL; i++) {
            ergebnisse.add(pool.submit(() -> {
                start.await();
                return fordereAn(antragId, key, TestBenutzer.freigeber());
            }));
        }
        start.countDown();
        Set<String> ids = new HashSet<>();
        List<Integer> codes = new ArrayList<>();
        int nichtWiederholungen = 0;
        for (Future<MvcResult> f : ergebnisse) {
            MvcResult r = f.get();
            codes.add(r.getResponse().getStatus());
            if (r.getResponse().getStatus() == 202) {
                ids.add(JsonPath.read(r.getResponse().getContentAsString(), "$.id"));
                if (r.getResponse().getHeader("Idempotency-Replayed") == null) {
                    nichtWiederholungen++;
                }
            }
        }
        pool.shutdown();

        assertThat(codes).as("Statuscodes").containsOnly(202);
        assertThat(ids).as("alle Antworten nennen dieselbe Auszahlung").hasSize(1);
        assertThat(nichtWiederholungen).as("genau eine Anfrage hat wirklich angelegt").isEqualTo(1);
        assertThat(anzahl("auszahlung WHERE antrag_id = ?::uuid", antragId)).isEqualTo(1);
        assertThat(anzahl("outbox_nachricht o JOIN auszahlung a ON a.id = o.auszahlung_id WHERE a.antrag_id = ?::uuid",
                antragId)).isEqualTo(1);

        // Der Worker zahlt genau einmal.
        int bearbeitet = verarbeiter.verarbeiteAlleFaelligen();
        assertThat(bearbeitet).isEqualTo(1);
        UUID auszahlungId = UUID.fromString(ids.iterator().next());
        assertThat(zahlungsdienst.istBezahlt(auszahlungId)).isTrue();
        assertThat(zahlungsdienst.anzahlBezahlt()).isEqualTo(1);
        mockMvc.perform(get("/api/antraege/{id}", antragId).with(authentication(TestBenutzer.revisor())))
                .andExpect(jsonPath("$.status").value("AUSGEZAHLT"));
        mockMvc.perform(get("/api/antraege/{id}/audit/pruefung", antragId).with(authentication(TestBenutzer.revisor())))
                .andExpect(jsonPath("$.gueltig").value(true));
    }

    // ---------- Anfordern ----------

    @Test
    void anfordernLiefert202MitMaskierterIbanUndLegtOutboxNachrichtAn() throws Exception {
        String antragId = BewilligterAntrag.legeAn(mockMvc, BewilligterAntrag.BEISPIEL_IBAN);

        MvcResult r = fordereAn(antragId, UUID.randomUUID().toString(), TestBenutzer.freigeber());

        assertThat(r.getResponse().getStatus()).isEqualTo(202);
        String body = r.getResponse().getContentAsString();
        assertThat(JsonPath.<String>read(body, "$.status")).isEqualTo("ANGEFORDERT");
        assertThat(JsonPath.<String>read(body, "$.ibanMaske")).isEqualTo("DE89 **** **** **** **30 00");
        assertThat(JsonPath.<Double>read(body, "$.betrag")).isEqualTo(100000.0);
        assertThat(JsonPath.<String>read(body, "$.angefordertVon")).isEqualTo("freigeber");
        assertThat(body).doesNotContain("0532013000");
        assertThat(anzahl("outbox_nachricht WHERE status = 'OFFEN' AND auszahlung_id = ?::uuid",
                JsonPath.<String>read(body, "$.id"))).isEqualTo(1);
        // Noch nicht ausgezahlt: Der Antrag bleibt BEWILLIGT, bis der Worker lief.
        mockMvc.perform(get("/api/antraege/{id}", antragId).with(authentication(TestBenutzer.revisor())))
                .andExpect(jsonPath("$.status").value("BEWILLIGT"));
    }

    @Test
    void wiederholungMitGleichemSchluesselLiefertDieselbeAuszahlung() throws Exception {
        String antragId = BewilligterAntrag.legeAn(mockMvc, BewilligterAntrag.BEISPIEL_IBAN);
        String key = UUID.randomUUID().toString();
        MvcResult erste = fordereAn(antragId, key, TestBenutzer.freigeber());
        MvcResult zweite = fordereAn(antragId, key, TestBenutzer.freigeber());

        assertThat(zweite.getResponse().getStatus()).isEqualTo(202);
        assertThat(zweite.getResponse().getHeader("Idempotency-Replayed")).isEqualTo("true");
        assertThat(JsonPath.<String>read(zweite.getResponse().getContentAsString(), "$.id"))
                .isEqualTo(JsonPath.<String>read(erste.getResponse().getContentAsString(), "$.id"));
        assertThat(anzahl("auszahlung WHERE antrag_id = ?::uuid", antragId)).isEqualTo(1);
        // Auch nach der Ausführung liefert die Wiederholung dieselbe (jetzt ausgezahlte) Auszahlung.
        verarbeiter.verarbeiteAlleFaelligen();
        MvcResult dritte = fordereAn(antragId, key, TestBenutzer.freigeber());
        assertThat(dritte.getResponse().getStatus()).isEqualTo(202);
        assertThat(JsonPath.<String>read(dritte.getResponse().getContentAsString(), "$.status")).isEqualTo("AUSGEZAHLT");
    }

    @Test
    void ohneIdempotencyKeyLiefert428UndLegtNichtsAn() throws Exception {
        String antragId = BewilligterAntrag.legeAn(mockMvc, BewilligterAntrag.BEISPIEL_IBAN);

        assertThat(fordereAn(antragId, null, TestBenutzer.freigeber()).getResponse().getStatus()).isEqualTo(428);
        assertThat(fordereAn(antragId, "zu kurz", TestBenutzer.freigeber()).getResponse().getStatus()).isEqualTo(400);
        assertThat(anzahl("auszahlung WHERE antrag_id = ?::uuid", antragId)).isZero();
    }

    @Test
    void anderesKeyFuerDenselbenAntragLiefert409UndGleicherKeyFuerAnderenAntragLiefert422() throws Exception {
        String a = BewilligterAntrag.legeAn(mockMvc, BewilligterAntrag.BEISPIEL_IBAN);
        String b = BewilligterAntrag.legeAn(mockMvc, BewilligterAntrag.BEISPIEL_IBAN);
        String key = UUID.randomUUID().toString();
        assertThat(fordereAn(a, key, TestBenutzer.freigeber()).getResponse().getStatus()).isEqualTo(202);

        assertThat(fordereAn(a, UUID.randomUUID().toString(), TestBenutzer.freigeber()).getResponse().getStatus())
                .isEqualTo(409);
        assertThat(fordereAn(b, key, TestBenutzer.freigeber()).getResponse().getStatus()).isEqualTo(422);
        assertThat(anzahl("auszahlung WHERE antrag_id = ?::uuid", a)).isEqualTo(1);
        assertThat(anzahl("auszahlung WHERE antrag_id = ?::uuid", b)).isZero();
    }

    @Test
    void zwanzigGleichzeitigeAnforderungenMitVerschiedenenSchluesselnErgebenGenauEineAuszahlung() throws Exception {
        String antragId = BewilligterAntrag.legeAn(mockMvc, BewilligterAntrag.BEISPIEL_IBAN);
        ExecutorService pool = Executors.newFixedThreadPool(ANZAHL);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<MvcResult>> ergebnisse = new ArrayList<>();
        for (int i = 0; i < ANZAHL; i++) {
            ergebnisse.add(pool.submit(() -> {
                start.await();
                return fordereAn(antragId, UUID.randomUUID().toString(), TestBenutzer.freigeber());
            }));
        }
        start.countDown();
        List<Integer> codes = new ArrayList<>();
        for (Future<MvcResult> f : ergebnisse) {
            codes.add(f.get().getResponse().getStatus());
        }
        pool.shutdown();

        assertThat(codes.stream().filter(c -> c == 202).count()).as("Codes: %s", codes).isEqualTo(1);
        assertThat(codes.stream().filter(c -> c == 409).count()).as("Codes: %s", codes).isEqualTo(ANZAHL - 1);
        assertThat(anzahl("auszahlung WHERE antrag_id = ?::uuid", antragId)).isEqualTo(1);
        assertThat(anzahl("outbox_nachricht o JOIN auszahlung a ON a.id = o.auszahlung_id WHERE a.antrag_id = ?::uuid",
                antragId)).isEqualTo(1);
    }

    @Test
    void antragOhneBewilligungLiefert409UndAntragOhneIbanLiefert422() throws Exception {
        String unbewilligt = BewilligterAntrag.legeUnbewilligtAn(mockMvc, BewilligterAntrag.BEISPIEL_IBAN);
        String ohneIban = BewilligterAntrag.legeAn(mockMvc, null);

        assertThat(fordereAn(unbewilligt, UUID.randomUUID().toString(), TestBenutzer.freigeber()).getResponse().getStatus())
                .isEqualTo(409);
        assertThat(fordereAn(ohneIban, UUID.randomUUID().toString(), TestBenutzer.freigeber()).getResponse().getStatus())
                .isEqualTo(422);
        assertThat(anzahl("auszahlung WHERE antrag_id IN (?::uuid, ?::uuid)", unbewilligt, ohneIban)).isZero();
        // Der Schlüssel ist nach dem Fehler nicht "verbraucht".
        assertThat(anzahl("idempotenz_eintrag WHERE operation = 'AUSZAHLUNG_ANFORDERN' AND ergebnis_id IS NULL")).isZero();
    }

    @ParameterizedTest
    @ValueSource(strings = {"berater", "sachbearbeiter", "revisor"})
    void nurDerFreigeberDarfAuszahlungAnfordern(String rolle) throws Exception {
        String antragId = BewilligterAntrag.legeAn(mockMvc, BewilligterAntrag.BEISPIEL_IBAN);
        BenutzerAuthentication wer = switch (rolle) {
            case "berater" -> TestBenutzer.berater("hausbank-nord");
            case "sachbearbeiter" -> TestBenutzer.sachbearbeiter();
            default -> TestBenutzer.revisor();
        };
        assertThat(fordereAn(antragId, UUID.randomUUID().toString(), wer).getResponse().getStatus()).isEqualTo(403);
        assertThat(anzahl("auszahlung WHERE antrag_id = ?::uuid", antragId)).isZero();
        // Ohne Anmeldung: 401.
        mockMvc.perform(post("/api/antraege/{id}/auszahlung", antragId).header("Idempotency-Key", UUID.randomUUID().toString()))
                .andExpect(status().isUnauthorized());
    }

    @ParameterizedTest
    @ValueSource(strings = {"BERATER", "SACHBEARBEITER", "FREIGEBER", "REVISOR"})
    void statusAusgezahltKannNiemandPerStatuswechselSetzen(String rolle) throws Exception {
        String antragId = BewilligterAntrag.legeAn(mockMvc, BewilligterAntrag.BEISPIEL_IBAN);
        BenutzerAuthentication wer = switch (rolle) {
            case "BERATER" -> TestBenutzer.berater("hausbank-nord");
            case "SACHBEARBEITER" -> TestBenutzer.sachbearbeiter();
            case "FREIGEBER" -> TestBenutzer.freigeber();
            default -> TestBenutzer.revisor();
        };
        int code = mockMvc.perform(post("/api/antraege/{id}/statuswechsel", antragId).with(authentication(wer))
                        .header("If-Match", "\"" + BewilligterAntrag.version(mockMvc, antragId) + "\"").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"neuerStatus\": \"AUSGEZAHLT\"}"))
                .andReturn().getResponse().getStatus();
        assertThat(code).isEqualTo(403);
        mockMvc.perform(get("/api/antraege/{id}", antragId).with(authentication(TestBenutzer.revisor())))
                .andExpect(jsonPath("$.status").value("BEWILLIGT"));
    }

    // ---------- Lesen ----------

    @Test
    void jedeRolleDarfLesenAberFremdeHausbankSiehtNichtsUndOhneAuszahlungGibtEs404() throws Exception {
        String antragId = BewilligterAntrag.legeAn(mockMvc, BewilligterAntrag.BEISPIEL_IBAN);
        mockMvc.perform(get("/api/antraege/{id}/auszahlung", antragId).with(authentication(TestBenutzer.revisor())))
                .andExpect(status().isNotFound());
        fordereAn(antragId, UUID.randomUUID().toString(), TestBenutzer.freigeber());

        for (BenutzerAuthentication wer : List.of(TestBenutzer.berater("hausbank-nord"), TestBenutzer.sachbearbeiter(),
                TestBenutzer.freigeber(), TestBenutzer.revisor())) {
            mockMvc.perform(get("/api/antraege/{id}/auszahlung", antragId).with(authentication(wer)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("ANGEFORDERT"))
                    .andExpect(jsonPath("$.ibanMaske").value("DE89 **** **** **** **30 00"));
        }
        // Mandantentrennung: Berater einer anderen Hausbank bekommt 404, nicht 403.
        mockMvc.perform(get("/api/antraege/{id}/auszahlung", antragId)
                        .with(authentication(TestBenutzer.berater("hausbank-sued"))))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/antraege/{id}/auszahlung", antragId)).andExpect(status().isUnauthorized());
    }

    // ---------- Worker ----------

    @Test
    void workerFuehrtAuszahlungAusSetztAntragAufAusgezahltUndSchreibtAuditEintrag() throws Exception {
        String antragId = BewilligterAntrag.legeAn(mockMvc, BewilligterAntrag.BEISPIEL_IBAN);
        fordereAn(antragId, UUID.randomUUID().toString(), TestBenutzer.freigeber());

        assertThat(verarbeiter.verarbeiteAlleFaelligen()).isEqualTo(1);
        assertThat(verarbeiter.verarbeiteAlleFaelligen()).as("nichts mehr zu tun").isZero();

        mockMvc.perform(get("/api/antraege/{id}/auszahlung", antragId).with(authentication(TestBenutzer.revisor())))
                .andExpect(jsonPath("$.status").value("AUSGEZAHLT"))
                .andExpect(jsonPath("$.zahlungsreferenz").value(org.hamcrest.Matchers.startsWith("SIM-")))
                .andExpect(jsonPath("$.versuche").value(1));
        mockMvc.perform(get("/api/antraege/{id}", antragId).with(authentication(TestBenutzer.revisor())))
                .andExpect(jsonPath("$.status").value("AUSGEZAHLT"));
        mockMvc.perform(get("/api/antraege/{id}/historie", antragId).with(authentication(TestBenutzer.revisor())))
                .andExpect(jsonPath("$[-1:].nachStatus").value("AUSGEZAHLT"))
                .andExpect(jsonPath("$[-1:].bearbeiter").value("system-auszahlung"));
        mockMvc.perform(get("/api/antraege/{id}/audit/pruefung", antragId).with(authentication(TestBenutzer.revisor())))
                .andExpect(jsonPath("$.gueltig").value(true));
        // Danach ist keine weitere Auszahlung mehr möglich.
        assertThat(fordereAn(antragId, UUID.randomUUID().toString(), TestBenutzer.freigeber()).getResponse().getStatus())
                .isEqualTo(409);
    }

    @Test
    void workerWiederholtFehlgeschlageneZahlungenUndHatSchliesslichErfolg() throws Exception {
        zahlungsdienst.setzeFehlschlaegeVorErfolg(2);
        String antragId = BewilligterAntrag.legeAn(mockMvc, BewilligterAntrag.BEISPIEL_IBAN);
        fordereAn(antragId, UUID.randomUUID().toString(), TestBenutzer.freigeber());

        verarbeiter.verarbeiteNaechste();
        assertThat(nachrichtStatus(antragId)).isEqualTo("OFFEN");
        assertThat(versuche(antragId)).isEqualTo(1);
        verarbeiter.verarbeiteNaechste();
        assertThat(versuche(antragId)).isEqualTo(2);
        assertThat(zahlungsdienst.anzahlBezahlt()).isZero();
        mockMvc.perform(get("/api/antraege/{id}", antragId).with(authentication(TestBenutzer.revisor())))
                .andExpect(jsonPath("$.status").value("BEWILLIGT"));
        verarbeiter.verarbeiteNaechste();

        assertThat(nachrichtStatus(antragId)).isEqualTo("VERARBEITET");
        assertThat(versuche(antragId)).isEqualTo(3);
        assertThat(zahlungsdienst.anzahlBezahlt()).isEqualTo(1);
        mockMvc.perform(get("/api/antraege/{id}", antragId).with(authentication(TestBenutzer.revisor())))
                .andExpect(jsonPath("$.status").value("AUSGEZAHLT"));
    }

    @Test
    void nachFuenfFehlversuchenIstDieNachrichtImStatusFehlerUndDerAntragBleibtBewilligt() throws Exception {
        zahlungsdienst.setzeFehlschlaegeVorErfolg(99);
        String antragId = BewilligterAntrag.legeAn(mockMvc, BewilligterAntrag.BEISPIEL_IBAN);
        fordereAn(antragId, UUID.randomUUID().toString(), TestBenutzer.freigeber());

        for (int i = 0; i < 5; i++) {
            assertThat(verarbeiter.verarbeiteNaechste()).isTrue();
        }
        assertThat(verarbeiter.verarbeiteNaechste()).as("nach FEHLER nicht erneut abgeholt").isFalse();

        assertThat(nachrichtStatus(antragId)).isEqualTo("FEHLER");
        assertThat(versuche(antragId)).isEqualTo(5);
        assertThat(jdbc.queryForObject("SELECT o.letzter_fehler FROM outbox_nachricht o JOIN auszahlung a "
                + "ON a.id = o.auszahlung_id WHERE a.antrag_id = ?::uuid", String.class, antragId))
                .contains("Zahlungsdienst");
        mockMvc.perform(get("/api/antraege/{id}/auszahlung", antragId).with(authentication(TestBenutzer.revisor())))
                .andExpect(jsonPath("$.status").value("FEHLGESCHLAGEN"));
        mockMvc.perform(get("/api/antraege/{id}", antragId).with(authentication(TestBenutzer.revisor())))
                .andExpect(jsonPath("$.status").value("BEWILLIGT"));
        mockMvc.perform(get("/api/antraege/{id}/audit/pruefung", antragId).with(authentication(TestBenutzer.revisor())))
                .andExpect(jsonPath("$.gueltig").value(true));
        assertThat(zahlungsdienst.anzahlBezahlt()).isZero();
    }

    @Test
    void zweiGleichzeitigeWorkerNehmenSichKeineNachrichtWeg() throws Exception {
        int nachrichten = 8;
        List<String> antraege = new ArrayList<>();
        for (int i = 0; i < nachrichten; i++) {
            String id = BewilligterAntrag.legeAn(mockMvc, BewilligterAntrag.BEISPIEL_IBAN);
            fordereAn(id, UUID.randomUUID().toString(), TestBenutzer.freigeber());
            antraege.add(id);
        }

        ExecutorService pool = Executors.newFixedThreadPool(4);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Integer>> worker = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            worker.add(pool.submit(() -> {
                start.await();
                return verarbeiter.verarbeiteAlleFaelligen();
            }));
        }
        start.countDown();
        int summe = 0;
        for (Future<Integer> f : worker) {
            summe += f.get();
        }
        pool.shutdown();

        assertThat(summe).as("jede Nachricht wurde genau einmal bearbeitet").isEqualTo(nachrichten);
        assertThat(zahlungsdienst.anzahlBezahlt()).isEqualTo(nachrichten);
        for (String id : antraege) {
            assertThat(nachrichtStatus(id)).isEqualTo("VERARBEITET");
            assertThat(versuche(id)).isEqualTo(1);
        }
    }

    // ---------- Datenschutz ----------

    @Test
    void inAuszahlungUndOutboxStehtKeineIbanImKlartext() throws Exception {
        String antragId = BewilligterAntrag.legeAn(mockMvc, BewilligterAntrag.BEISPIEL_IBAN);
        fordereAn(antragId, UUID.randomUUID().toString(), TestBenutzer.freigeber());
        verarbeiter.verarbeiteAlleFaelligen();

        for (String tabelle : List.of("auszahlung", "outbox_nachricht", "idempotenz_eintrag", "audit_eintrag")) {
            assertThat(anzahl(tabelle + " t WHERE t::text LIKE '%0532013000%' OR t::text LIKE '%DE89370400440532013000%'"))
                    .as("Klartext-IBAN in Tabelle %s", tabelle).isZero();
        }
    }

    private String nachrichtStatus(String antragId) {
        return jdbc.queryForObject("SELECT o.status FROM outbox_nachricht o JOIN auszahlung a ON a.id = o.auszahlung_id "
                + "WHERE a.antrag_id = ?::uuid", String.class, antragId);
    }

    private int versuche(String antragId) {
        return jdbc.queryForObject("SELECT o.versuche FROM outbox_nachricht o JOIN auszahlung a ON a.id = o.auszahlung_id "
                + "WHERE a.antrag_id = ?::uuid", Integer.class, antragId);
    }
}
