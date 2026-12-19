-- V7: Audit-Kette. Jeder Eintrag bekommt eine laufende Nummer je Antrag (lfd_nr) und einen HMAC,
-- der den Inhalt UND den HMAC des Vorgängers abdeckt. Wer einen Eintrag ändert, löscht oder
-- vertauscht, bricht die Kette; die Prüfung (GET .../audit/pruefung) findet die Stelle.
-- Der HMAC-Schlüssel steht NICHT in der Datenbank, sondern in der Konfiguration der Anwendung.
--
-- Beim Anlegen eines Antrags gibt es keinen Vorstatus: von_status darf jetzt NULL sein.

ALTER TABLE audit_eintrag ALTER COLUMN von_status DROP NOT NULL;

ALTER TABLE audit_eintrag ADD COLUMN lfd_nr    INTEGER;
ALTER TABLE audit_eintrag ADD COLUMN hmac      VARCHAR(64);
ALTER TABLE audit_eintrag ADD COLUMN vor_kette BOOLEAN NOT NULL DEFAULT FALSE;

-- Einträge aus der Zeit VOR der Kette: nummerieren (nach Zeitpunkt) und als "vor Einführung der Kette"
-- markieren. Sie haben keinen HMAC und sind nicht manipulationsgeschützt.
UPDATE audit_eintrag a
   SET lfd_nr = n.nr, vor_kette = TRUE
  FROM (SELECT id, ROW_NUMBER() OVER (PARTITION BY antrag_id ORDER BY zeitpunkt, id) AS nr
          FROM audit_eintrag) n
 WHERE a.id = n.id;

ALTER TABLE audit_eintrag ALTER COLUMN lfd_nr SET NOT NULL;

-- Je Antrag gibt es jede Nummer nur einmal: zwei gleichzeitige Schreiber können nicht beide Nummer 5 vergeben.
ALTER TABLE audit_eintrag ADD CONSTRAINT uq_audit_antrag_lfd_nr UNIQUE (antrag_id, lfd_nr);

-- Ein Eintrag ohne HMAC ist nur als "vor der Kette" erlaubt.
ALTER TABLE audit_eintrag ADD CONSTRAINT ck_audit_hmac_oder_vor_kette CHECK (vor_kette OR hmac IS NOT NULL);
