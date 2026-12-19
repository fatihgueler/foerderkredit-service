-- V11: Auszahlung und Transactional Outbox.
--
-- Eine Auszahlung wird nicht "direkt" ausgeführt, sondern erst vorgemerkt: Die Anfrage schreibt in EINER
-- Transaktion die Auszahlung UND eine Nachricht in die Outbox. Ein Worker holt die Nachrichten später ab
-- (FOR UPDATE SKIP LOCKED) und ruft den Zahlungsdienst auf. So gehen weder Auszahlung noch Nachricht
-- einzeln verloren (Entweder beides oder nichts), und zwei Instanzen der Anwendung nehmen sich nie
-- dieselbe Nachricht weg.
CREATE TABLE auszahlung (
    id                UUID          PRIMARY KEY,
    -- Pro Antrag höchstens EINE Auszahlung, auch bei gleichzeitigen Anfragen mit verschiedenen Schlüsseln.
    antrag_id         UUID          NOT NULL UNIQUE REFERENCES antrag (id),
    betrag            NUMERIC(15,2) NOT NULL CHECK (betrag > 0),
    status            VARCHAR(20)   NOT NULL CHECK (status IN ('ANGEFORDERT', 'AUSGEZAHLT', 'FEHLGESCHLAGEN')),
    angefordert_von   VARCHAR(100)  NOT NULL,
    angefordert_am    TIMESTAMPTZ   NOT NULL,
    abgeschlossen_am  TIMESTAMPTZ,
    zahlungsreferenz  VARCHAR(60)
);

CREATE TABLE outbox_nachricht (
    id                UUID          PRIMARY KEY,
    typ               VARCHAR(40)   NOT NULL,
    auszahlung_id     UUID          NOT NULL REFERENCES auszahlung (id),
    status            VARCHAR(20)   NOT NULL CHECK (status IN ('OFFEN', 'VERARBEITET', 'FEHLER')),
    versuche          INTEGER       NOT NULL DEFAULT 0,
    naechster_versuch TIMESTAMPTZ   NOT NULL,
    letzter_fehler    VARCHAR(500),
    erstellt_am       TIMESTAMPTZ   NOT NULL,
    verarbeitet_am    TIMESTAMPTZ
);

-- Der Worker sucht nur offene, fällige Nachrichten.
CREATE INDEX idx_outbox_offen ON outbox_nachricht (naechster_versuch) WHERE status = 'OFFEN';

DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'foerderkredit_app') THEN
        GRANT SELECT, INSERT, UPDATE ON auszahlung TO foerderkredit_app;
        GRANT SELECT, INSERT, UPDATE ON outbox_nachricht TO foerderkredit_app;
    END IF;
END
$$;
