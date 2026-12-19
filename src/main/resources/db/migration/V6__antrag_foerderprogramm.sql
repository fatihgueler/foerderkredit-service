-- V6: Jeder neue Antrag gehört zu einem Förderprogramm. Der Sollzins des Antrags wird beim Anlegen
-- aus dem Programm KOPIERT (eingefroren): Ändert sich später der Zinssatz des Programms, bleiben
-- bestehende Anträge unverändert.
--
-- Anträge von vor dieser Migration haben kein Programm (NULL). Sie behalten ihren bisherigen Zins.

ALTER TABLE antrag ADD COLUMN foerderprogramm_code VARCHAR(40) REFERENCES foerderprogramm (code);
