-- V12: Zähler für das Rate Limiting (feste Zeitfenster). Die Zähler liegen in der Datenbank, nicht im
-- Speicher einer Instanz: Läuft die API mehrfach (hinter einem Reverse Proxy), gilt das Limit für alle
-- Instanzen zusammen. Alte Fenster räumt die Anwendung regelmäßig weg (DELETE).
CREATE TABLE ratelimit_zaehler (
    schluessel    VARCHAR(200) NOT NULL,
    fenster_start TIMESTAMPTZ  NOT NULL,
    anzahl        INTEGER      NOT NULL,
    PRIMARY KEY (schluessel, fenster_start)
);

DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'foerderkredit_app') THEN
        GRANT SELECT, INSERT, UPDATE, DELETE ON ratelimit_zaehler TO foerderkredit_app;
    END IF;
END
$$;
