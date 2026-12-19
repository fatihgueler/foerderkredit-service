import { useState } from "react";
import { FehlerAnzeige, Laden, Seitenkopf } from "@/components/Bausteine";
import { Button } from "@/components/ui/button";
import { Card, CardContent } from "@/components/ui/card";
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from "@/components/ui/table";
import { api } from "@/lib/api";
import { alsEuro } from "@/lib/format";
import { Link } from "@/lib/router";
import { useLaden } from "@/lib/useLaden";

const RATEN_JE_SEITE = 12;

export function TilgungsplanSeite({ id }: { id: string }) {
  const plan = useLaden(() => api.tilgungsplan(id), [id]);
  const [seite, setSeite] = useState(0);
  if (plan.fehler) return <FehlerAnzeige fehler={plan.fehler} />;
  if (!plan.daten) return <Laden />;
  const p = plan.daten;
  const seiten = Math.ceil(p.raten.length / RATEN_JE_SEITE);

  return (
    <>
      <Seitenkopf titel="Tilgungsplan">
        <Button variant="outline" asChild><Link to={`/antraege/${id}`}>Zurück zum Antrag</Link></Button>
      </Seitenkopf>
      <p className="mb-4 text-sm text-muted-foreground">
        {p.raten.length} Monatsraten, Zinsen insgesamt <strong data-testid="gesamtzinsen">{alsEuro(p.gesamtZinsen)}</strong>, Tilgung insgesamt {alsEuro(p.gesamtTilgung)}.
      </p>
      <Card><CardContent className="pt-6">
        <Table>
          <TableHeader><TableRow>
            <TableHead>Monat</TableHead><TableHead>Datum</TableHead>
            <TableHead className="text-right">Zinsen</TableHead><TableHead className="text-right">Tilgung</TableHead>
            <TableHead className="text-right">Rate</TableHead><TableHead className="text-right">Restschuld</TableHead>
          </TableRow></TableHeader>
          <TableBody>
            {p.raten.slice(seite * RATEN_JE_SEITE, (seite + 1) * RATEN_JE_SEITE).map((r) => (
              <TableRow key={r.monat}>
                <TableCell>{r.monat}</TableCell><TableCell>{r.datum}</TableCell>
                <TableCell className="text-right">{alsEuro(r.zinsanteil)}</TableCell><TableCell className="text-right">{alsEuro(r.tilgungsanteil)}</TableCell>
                <TableCell className="text-right">{alsEuro(r.rate)}</TableCell><TableCell className="text-right">{alsEuro(r.restschuld)}</TableCell>
              </TableRow>
            ))}
          </TableBody>
        </Table>
        <div className="mt-4 flex items-center justify-between text-sm">
          <span>Jahr {seite + 1} von {seiten}</span>
          <div className="flex gap-2">
            <Button variant="outline" size="sm" disabled={seite === 0} onClick={() => setSeite(seite - 1)}>Zurück</Button>
            <Button variant="outline" size="sm" disabled={seite + 1 >= seiten} onClick={() => setSeite(seite + 1)}>Weiter</Button>
          </div>
        </div>
      </CardContent></Card>
    </>
  );
}
