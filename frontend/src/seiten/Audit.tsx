import { useState } from "react";
import { FehlerAnzeige, Seitenkopf } from "@/components/Bausteine";
import { Alert, AlertDescription, AlertTitle } from "@/components/ui/alert";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from "@/components/ui/table";
import { api, ApiFehler } from "@/lib/api";
import { aktuelleAnmeldung } from "@/lib/auth";
import { alsDatumZeit } from "@/lib/format";
import { hatRolle, STATUS_TEXT } from "@/lib/rechte";
import { gehezu } from "@/lib/router";
import type { KettenPruefung } from "@/lib/typen";
import { useLaden } from "@/lib/useLaden";

export function Audit() {
  const rollen = aktuelleAnmeldung()?.rollen ?? [];
  const gewaehlt = new URLSearchParams(window.location.search).get("antrag") ?? "";
  const antraege = useLaden(() => api.antraege("", 0, 50), []);
  const historie = useLaden(async () => (gewaehlt ? api.historie(gewaehlt) : []), [gewaehlt]);
  const [kette, setKette] = useState<KettenPruefung | null>(null);
  const [fehler, setFehler] = useState<ApiFehler | null>(null);

  async function pruefeKette() {
    setFehler(null);
    try { setKette(await api.kettenpruefung(gewaehlt)); } catch (e) { setFehler(e as ApiFehler); }
  }

  return (
    <>
      <Seitenkopf titel="Audit-Log" />
      <FehlerAnzeige fehler={fehler ?? antraege.fehler ?? historie.fehler} />
      <div className="mb-4 flex items-center gap-2">
        <label htmlFor="antragwahl" className="text-sm">Antrag:</label>
        <select id="antragwahl" className="h-9 min-w-80 rounded-md border bg-background px-3 text-sm" value={gewaehlt}
          onChange={(e) => { setKette(null); gehezu(e.target.value ? `/audit?antrag=${e.target.value}` : "/audit"); }}>
          <option value="">bitte wählen …</option>
          {antraege.daten?.inhalt.map((a) => <option key={a.id} value={a.id}>{a.antragstellerName} ({STATUS_TEXT[a.status]})</option>)}
        </select>
        {gewaehlt && hatRolle(rollen, "REVISOR") && <Button onClick={pruefeKette}>Kette prüfen</Button>}
      </div>

      {kette && (
        <Alert className="mb-4" variant={kette.gueltig ? "default" : "destructive"} data-testid="kettenpruefung">
          <AlertTitle>{kette.gueltig ? "Kette gültig" : "Kette beschädigt"}</AlertTitle>
          <AlertDescription>
            {kette.eintraegeGesamt} Einträge, {kette.geprueft} per HMAC geprüft, {kette.davonVorKette} aus der Zeit vor der Kette.
            {kette.grund && ` ${kette.grund} (erste Abweichung: Eintrag ${kette.ersteAbweichung}).`}
          </AlertDescription>
        </Alert>
      )}

      {gewaehlt && (
        <Card><CardHeader><CardTitle>Einträge</CardTitle></CardHeader><CardContent>
          <Table>
            <TableHeader><TableRow>
              <TableHead>Nr.</TableHead><TableHead>Zeitpunkt</TableHead><TableHead>Von</TableHead><TableHead>Nach</TableHead><TableHead>Bearbeiter</TableHead><TableHead>Kommentar</TableHead>
            </TableRow></TableHeader>
            <TableBody>
              {historie.daten?.map((h) => (
                <TableRow key={h.id}>
                  <TableCell>{h.lfdNr}</TableCell><TableCell>{alsDatumZeit(h.zeitpunkt)}</TableCell>
                  <TableCell>{h.vonStatus ? STATUS_TEXT[h.vonStatus] : "–"}</TableCell><TableCell>{STATUS_TEXT[h.nachStatus]}</TableCell>
                  <TableCell>{h.bearbeiter}</TableCell><TableCell>{h.kommentar ?? ""}{h.vorKette ? " (vor der Kette)" : ""}</TableCell>
                </TableRow>
              ))}
            </TableBody>
          </Table>
        </CardContent></Card>
      )}
    </>
  );
}
