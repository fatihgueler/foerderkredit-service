-- V8: Rechte des Datenbankbenutzers der ANWENDUNG (foerderkredit_app). Flyway läuft mit einem anderen
-- Benutzer (dem Besitzer der Tabellen). Der App-Benutzer darf im Audit-Log nur lesen und anhängen:
-- kein UPDATE, kein DELETE, kein TRUNCATE. Auch ein Fehler oder ein Angriff über die Anwendung
-- kann dadurch keinen Audit-Eintrag mehr ändern oder löschen.
--
-- Der Benutzer wird NICHT hier angelegt (sonst stünde ein Passwort in der Migration). Er entsteht
-- beim Start der Datenbank (docker/postgres-init/01-app-benutzer.sql). Gibt es ihn nicht (z. B. in
-- Tests, die mit dem Besitzer laufen), tut diese Migration nichts.

DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'foerderkredit_app') THEN
        GRANT USAGE ON SCHEMA public TO foerderkredit_app;
        -- Anträge werden angelegt und geändert, aber nie gelöscht.
        GRANT SELECT, INSERT, UPDATE ON antrag TO foerderkredit_app;
        -- Audit-Log: nur anhängen und lesen.
        GRANT SELECT, INSERT ON audit_eintrag TO foerderkredit_app;
        -- Förderprogramme pflegt eine Migration, nicht die Anwendung.
        GRANT SELECT ON foerderprogramm TO foerderkredit_app;
    END IF;
END
$$;
