-- V9: IBAN des Antragstellers (Auszahlungskonto), verschlüsselt gespeichert.
-- Im Klartext steht die IBAN NIE in der Datenbank. iban_maske (z. B. "DE89 **** **** **** **30 00")
-- ist nur für die Anzeige. iban_schluessel_version sagt, mit welchem Schlüssel verschlüsselt wurde.
ALTER TABLE antrag
    ADD COLUMN iban_verschluesselt     BYTEA,
    ADD COLUMN iban_schluessel_version INTEGER,
    ADD COLUMN iban_maske              VARCHAR(50),
    ADD CONSTRAINT ck_antrag_iban_vollstaendig CHECK (
        (iban_verschluesselt IS NULL AND iban_schluessel_version IS NULL AND iban_maske IS NULL)
        OR (iban_verschluesselt IS NOT NULL AND iban_schluessel_version IS NOT NULL AND iban_maske IS NOT NULL));
-- Die Rechte auf die Tabelle antrag (V8) gelten automatisch auch für die neuen Spalten.
