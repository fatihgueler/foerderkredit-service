-- V5: Förderprogramme. ALLE Programme sind frei erfunden (keine echten Förderprodukte).
-- Der Zinssatz gehört zum Programm, nicht zum Antrag: Der Antragsteller kann ihn nicht bestimmen.

CREATE TABLE foerderprogramm (
    code                VARCHAR(40)   PRIMARY KEY,
    name                VARCHAR(200)  NOT NULL,
    zinssatz_prozent    NUMERIC(5, 3) NOT NULL CHECK (zinssatz_prozent >= 0),
    hoechstbetrag       NUMERIC(15, 2) NOT NULL CHECK (hoechstbetrag > 0),
    min_laufzeit_jahre  INTEGER       NOT NULL CHECK (min_laufzeit_jahre >= 1),
    max_laufzeit_jahre  INTEGER       NOT NULL CHECK (max_laufzeit_jahre >= min_laufzeit_jahre)
);

INSERT INTO foerderprogramm (code, name, zinssatz_prozent, hoechstbetrag, min_laufzeit_jahre, max_laufzeit_jahre) VALUES
    ('ENERGIE_SANIERUNG',  'Energetische Sanierung (fiktives Programm)', 2.100,  500000.00,  5, 20),
    ('EXISTENZGRUENDUNG',  'Existenzgründung (fiktives Programm)',       3.400,  150000.00,  2, 10),
    ('DIGITALISIERUNG',    'Digitalisierung (fiktives Programm)',        2.800,  250000.00,  2,  8);
