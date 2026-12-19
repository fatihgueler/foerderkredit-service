package de.gueler.foerderkredit;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

/**
 * Prüft die Migration V7 an "echten Altdaten": Erst wird das Schema bis V6 aufgebaut und mit
 * Audit-Einträgen aus der Zeit VOR der Kette gefüllt, dann folgen V7 und V8.
 * Erwartung: Die alten Einträge werden je Antrag nach Zeitpunkt nummeriert und als "vor der Kette"
 * markiert (ohne HMAC), nichts geht verloren, und neue Einträge ohne HMAC sind danach verboten.
 */
@Testcontainers(disabledWithoutDocker = true)
class AuditMigrationIT {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    private Flyway flyway(String ziel) {
        return Flyway.configure()
                .dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())
                .locations("classpath:db/migration")
                .target(ziel)
                .load();
    }

    @Test
    void altEintraegeWerdenNummeriertUndAlsVorDerKetteMarkiert() throws Exception {
        flyway("6").migrate();
        try (Connection verbindung = java.sql.DriverManager.getConnection(POSTGRES.getJdbcUrl(),
                POSTGRES.getUsername(), POSTGRES.getPassword()); Statement sql = verbindung.createStatement()) {
            sql.execute("""
                    INSERT INTO antrag (id, hausbank_id, antragsteller_name, rechtsform, branche, bundesland,
                        mitarbeiter_anzahl, jahresumsatz, kreditbetrag, laufzeit_jahre, tilgungsfreie_jahre,
                        sollzins_prozent, verwendungszweck, status, erstellt_am, geaendert_am, version)
                    VALUES ('00000000-0000-0000-0000-0000000000a1', 'ALTBESTAND', 'Alt GmbH', 'GMBH', 'HANDWERK',
                        'NIEDERSACHSEN', 5, 100000.00, 50000.00, 10, 1, 4.000, 'Altfall', 'BEWILLIGT', now(), now(), 2)
                    """);
            // Absichtlich in falscher Reihenfolge eingefügt: Die Nummerierung folgt dem Zeitpunkt.
            sql.execute("""
                    INSERT INTO audit_eintrag (id, antrag_id, von_status, nach_status, bearbeiter, zeitpunkt) VALUES
                    ('00000000-0000-0000-0000-0000000000b2', '00000000-0000-0000-0000-0000000000a1',
                     'IN_PRUEFUNG', 'BEWILLIGT', 'zweiter', '2026-01-02 10:00:00+00'),
                    ('00000000-0000-0000-0000-0000000000b1', '00000000-0000-0000-0000-0000000000a1',
                     'EINGEREICHT', 'IN_PRUEFUNG', 'erster', '2026-01-01 10:00:00+00')
                    """);
        }

        flyway("latest").migrate();

        try (Connection verbindung = java.sql.DriverManager.getConnection(POSTGRES.getJdbcUrl(),
                POSTGRES.getUsername(), POSTGRES.getPassword()); Statement sql = verbindung.createStatement()) {
            ResultSet zeilen = sql.executeQuery("SELECT lfd_nr, bearbeiter, vor_kette, hmac FROM audit_eintrag "
                    + "WHERE antrag_id = '00000000-0000-0000-0000-0000000000a1' ORDER BY lfd_nr");
            assertThat(zeilen.next()).isTrue();
            assertThat(zeilen.getInt("lfd_nr")).isEqualTo(1);
            assertThat(zeilen.getString("bearbeiter")).isEqualTo("erster");
            assertThat(zeilen.getBoolean("vor_kette")).isTrue();
            assertThat(zeilen.getString("hmac")).isNull();
            assertThat(zeilen.next()).isTrue();
            assertThat(zeilen.getInt("lfd_nr")).isEqualTo(2);
            assertThat(zeilen.getString("bearbeiter")).isEqualTo("zweiter");
            assertThat(zeilen.getBoolean("vor_kette")).isTrue();
            assertThat(zeilen.next()).isFalse();

            // Neue Einträge ohne HMAC sind verboten; die Altdaten blieben dabei unverändert.
            org.assertj.core.api.Assertions.assertThatThrownBy(() -> sql.execute(
                    "INSERT INTO audit_eintrag (id, antrag_id, lfd_nr, nach_status, bearbeiter, zeitpunkt) VALUES "
                            + "(gen_random_uuid(), '00000000-0000-0000-0000-0000000000a1', 3, 'BEWILLIGT', 'x', now())"))
                    .hasMessageContaining("ck_audit_hmac_oder_vor_kette");
        }
    }
}
