-- V4: Mandantentrennung. Jeder Antrag gehört genau einer Hausbank (Mandant).
-- Hausbank-Berater sehen nur Anträge ihrer eigenen Hausbank. Die ID kommt aus dem Token
-- (Keycloak-Gruppe, z. B. 'hausbank-nord'), niemals aus dem Request-Body.
--
-- Bereits vorhandene Anträge (vor Einführung der Mandanten) bekommen den Platzhalter 'ALTBESTAND'.
-- Ihn hat keine Hausbank, also sehen Berater diese Anträge nicht. Förderbank und Revisor sehen alle.

ALTER TABLE antrag ADD COLUMN hausbank_id VARCHAR(50);
UPDATE antrag SET hausbank_id = 'ALTBESTAND' WHERE hausbank_id IS NULL;
ALTER TABLE antrag ALTER COLUMN hausbank_id SET NOT NULL;

-- Die Liste eines Beraters filtert immer nach hausbank_id (und optional nach Status).
CREATE INDEX idx_antrag_hausbank ON antrag (hausbank_id, status);
