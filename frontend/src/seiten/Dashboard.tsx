import { useState } from "react";
import { FehlerAnzeige, Laden, Seitenkopf, StatusBadge } from "@/components/Bausteine";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from "@/components/ui/table";
import { api } from "@/lib/api";
import { aktuelleAnmeldung } from "@/lib/auth";
import { alsEuro } from "@/lib/format";
import { hatRolle, STATUS_TEXT } from "@/lib/rechte";
import { Link } from "@/lib/router";
import { ALLE_STATUS, type AntragStatus } from "@/lib/typen";
import { useLaden } from "@/lib/useLaden";

const KENNZAHLEN: AntragStatus[] = ["EINGEREICHT", "IN_PRUEFUNG", "WARTET_AUF_FREIGABE", "BEWILLIGT", "AUSGEZAHLT"];

export function Dashboard() {
  const [status, setStatus] = useState<AntragStatus | "">("");
  const [seite, setSeite] = useState(0);
  const rollen = aktuelleAnmeldung()?.rollen ?? [];
  const zahlen = useLaden(
    async () => Promise.all(KENNZAHLEN.map(async (s) => [s, (await api.antraege(s, 0, 1)).gesamtAnzahl] as const)),
    [],
  );
  const liste = useLaden(() => api.antraege(status, seite), [status, seite]);

  return (
    <>
      <Seitenkopf titel="Anträge">
        {hatRolle(rollen, "HAUSBANK_BERATER") && (
          <Button asChild><Link to="/neu">Neuer Antrag</Link></Button>
        )}
      </Seitenkopf>

      <div className="mb-6 grid grid-cols-2 gap-4 md:grid-cols-5">
        {KENNZAHLEN.map((s) => (
          <Card key={s}>
            <CardHeader className="pb-2"><CardTitle className="text-sm text-muted-foreground">{STATUS_TEXT[s]}</CardTitle></CardHeader>
            <CardContent><p className="text-3xl font-semibold" data-testid={`zahl-${s}`}>
              {zahlen.daten?.find(([k]) => k === s)?.[1] ?? "–"}
            </p></CardContent>
          </Card>
        ))}
      </div>

      <div className="mb-4 flex items-center gap-2">
        <label htmlFor="statusfilter" className="text-sm">Status:</label>
        <select
          id="statusfilter"
          className="h-9 rounded-md border bg-background px-3 text-sm"
          value={status}
          onChange={(e) => { setSeite(0); setStatus(e.target.value as AntragStatus | ""); }}
        >
          <option value="">alle</option>
          {ALLE_STATUS.map((s) => <option key={s} value={s}>{STATUS_TEXT[s]}</option>)}
        </select>
      </div>

      <FehlerAnzeige fehler={liste.fehler} />
      {liste.laedt && !liste.daten ? <Laden /> : (
        <Card><CardContent className="pt-6">
          <Table>
            <TableHeader>
              <TableRow>
                <TableHead>Antragsteller</TableHead><TableHead>Programm</TableHead>
                <TableHead className="text-right">Kreditbetrag</TableHead><TableHead>Hausbank</TableHead><TableHead>Status</TableHead>
              </TableRow>
            </TableHeader>
            <TableBody>
              {liste.daten?.inhalt.length === 0 && (
                <TableRow><TableCell colSpan={5} className="text-muted-foreground">Keine Anträge gefunden.</TableCell></TableRow>
              )}
              {liste.daten?.inhalt.map((a) => (
                <TableRow key={a.id}>
                  <TableCell><Link className="font-medium underline-offset-4 hover:underline" to={`/antraege/${a.id}`}>{a.antragstellerName}</Link></TableCell>
                  <TableCell>{a.foerderprogramm ?? "–"}</TableCell>
                  <TableCell className="text-right">{alsEuro(a.kreditbetrag)}</TableCell>
                  <TableCell>{a.hausbankId}</TableCell>
                  <TableCell><StatusBadge status={a.status} /></TableCell>
                </TableRow>
              ))}
            </TableBody>
          </Table>
          {liste.daten && liste.daten.gesamtSeiten > 1 && (
            <div className="mt-4 flex items-center justify-between text-sm">
              <span>Seite {liste.daten.seite + 1} von {liste.daten.gesamtSeiten} ({liste.daten.gesamtAnzahl} Anträge)</span>
              <div className="flex gap-2">
                <Button variant="outline" size="sm" disabled={seite === 0} onClick={() => setSeite(seite - 1)}>Zurück</Button>
                <Button variant="outline" size="sm" disabled={seite + 1 >= liste.daten.gesamtSeiten} onClick={() => setSeite(seite + 1)}>Weiter</Button>
              </div>
            </div>
          )}
        </CardContent></Card>
      )}
    </>
  );
}
