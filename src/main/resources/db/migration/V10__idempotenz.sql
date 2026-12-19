-- V10: Idempotency-Key. Ein Client darf dieselbe Anfrage mit demselben Schlüssel beliebig oft senden
-- (Netzwerkfehler, Doppelklick, Wiederholung), ohne dass sie doppelt ausgeführt wird.
--
-- Die Eindeutigkeit stellt der PRIMARY KEY sicher, nicht die Anwendung: Fügen zwei Anfragen gleichzeitig
-- denselben Schlüssel ein, wartet die zweite in der Datenbank, bis die erste committet (oder zurückrollt).
-- Der Eintrag entsteht in derselben Transaktion wie die Änderung selbst.
CREATE TABLE idempotenz_eintrag (
    kennung       VARCHAR(100) NOT NULL,
    operation     VARCHAR(60)  NOT NULL,
    schluessel    VARCHAR(100) NOT NULL,
    -- Fingerabdruck der Anfrage: derselbe Schlüssel mit anderem Inhalt ist ein Fehler (422).
    anfrage_hash  VARCHAR(64)  NOT NULL,
    -- ID der angelegten Ressource (Antrag bzw. Auszahlung); wird in derselben Transaktion gesetzt.
    ergebnis_id   UUID,
    erstellt_am   TIMESTAMPTZ  NOT NULL,
    PRIMARY KEY (kennung, operation, schluessel)
);

DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'foerderkredit_app') THEN
        GRANT SELECT, INSERT, UPDATE ON idempotenz_eintrag TO foerderkredit_app;
    END IF;
END
$$;
