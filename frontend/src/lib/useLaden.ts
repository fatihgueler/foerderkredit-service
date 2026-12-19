import { useCallback, useEffect, useState } from "react";
import { ApiFehler } from "./api";

/** Lädt Daten beim Anzeigen einer Seite und liefert Ladezustand, Fehler und eine Funktion zum Neuladen. */
export function useLaden<T>(lader: () => Promise<T>, abhaengigkeiten: unknown[]) {
  const [daten, setDaten] = useState<T | null>(null);
  const [fehler, setFehler] = useState<ApiFehler | null>(null);
  const [laedt, setLaedt] = useState(true);

  // eslint-disable-next-line react-hooks/exhaustive-deps
  const neuLaden = useCallback(async () => {
    setLaedt(true);
    try {
      setDaten(await lader());
      setFehler(null);
    } catch (e) {
      setFehler(e instanceof ApiFehler ? e : new ApiFehler(0, "Fehler", String(e)));
    } finally {
      setLaedt(false);
    }
  }, abhaengigkeiten);

  useEffect(() => {
    void neuLaden();
  }, [neuLaden]);

  return { daten, fehler, laedt, neuLaden };
}
