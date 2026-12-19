import { useState } from "react";
import { FehlerAnzeige, Laden, Seitenkopf } from "@/components/Bausteine";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from "@/components/ui/table";
import { api, ApiFehler } from "@/lib/api";
import { aktuelleAnmeldung } from "@/lib/auth";
import { alsEuro } from "@/lib/format";
import { hatRolle } from "@/lib/rechte";
import { Link } from "@/lib/router";
import { useLaden } from "@/lib/useLaden";

/** Arbeitsliste der Förderbank: Anträge, die auf Freigabe warten, und bewilligte Anträge ohne Auszahlung. */
export function Freigabe() {
  const rollen = aktuelleAnmeldung()?.rollen ?? [];
  const wartend = useLaden(() => api.antraege("WARTET_AUF_FREIGABE", 0, 50), []);
  const bewilligt = useLaden(() => api.antraege("BEWILLIGT", 0, 50), []);
  const [fehler, setFehler] = useState<ApiFehler | null>(null);
  const darfFreigeben = hatRolle(rollen, "FOERDERBANK_FREIGEBER");

  async function entscheide(id: string, version: number, ziel: "BEWILLIGT" | "ABGELEHNT") {
    setFehler(null);
    try {
      await api.statuswechsel(id, version, ziel, "");
    } catch (e) {
      // z. B. 403 "Vier-Augen-Prinzip": Wer geprüft hat, darf nicht selbst freigeben.
      setFehler(e instanceof ApiFehler ? e : new ApiFehler(0, "Fehler", String(e)));
    }
    void wartend.neuLaden();
    void bewilligt.neuLaden();
  }

  return (
    <>
      <Seitenkopf titel="Freigabe" />
      <FehlerAnzeige fehler={fehler ?? wartend.fehler ?? bewilligt.fehler} />
      <Card className="mb-6">
        <CardHeader><CardTitle>Wartet auf Freigabe</CardTitle></CardHeader>
        <CardContent>
          {wartend.laedt && !wartend.daten ? <Laden /> : (
            <Table>
              <TableHeader><TableRow>
                <TableHead>Antragsteller</TableHead><TableHead className="text-right">Kreditbetrag</TableHead><TableHead>Hausbank</TableHead><TableHead />
              </TableRow></TableHeader>
              <TableBody>
                {wartend.daten?.inhalt.length === 0 && <TableRow><TableCell colSpan={4} className="text-muted-foreground">Keine Anträge warten auf Freigabe.</TableCell></TableRow>}
                {wartend.daten?.inhalt.map((a) => (
                  <TableRow key={a.id}>
                    <TableCell><Link className="font-medium underline-offset-4 hover:underline" to={`/antraege/${a.id}`}>{a.antragstellerName}</Link></TableCell>
                    <TableCell className="text-right">{alsEuro(a.kreditbetrag)}</TableCell><TableCell>{a.hausbankId}</TableCell>
                    <TableCell className="space-x-2 text-right">
                      {darfFreigeben && <>
                        <Button size="sm" onClick={() => entscheide(a.id, a.version, "BEWILLIGT")}>Bewilligen</Button>
                        <Button size="sm" variant="outline" onClick={() => entscheide(a.id, a.version, "ABGELEHNT")}>Ablehnen</Button>
                      </>}
                    </TableCell>
                  </TableRow>
                ))}
              </TableBody>
            </Table>
          )}
        </CardContent>
      </Card>
      <Card>
        <CardHeader><CardTitle>Bewilligt, Auszahlung offen</CardTitle></CardHeader>
        <CardContent>
          <Table>
            <TableHeader><TableRow><TableHead>Antragsteller</TableHead><TableHead className="text-right">Kreditbetrag</TableHead><TableHead>IBAN</TableHead></TableRow></TableHeader>
            <TableBody>
              {bewilligt.daten?.inhalt.length === 0 && <TableRow><TableCell colSpan={3} className="text-muted-foreground">Keine bewilligten Anträge.</TableCell></TableRow>}
              {bewilligt.daten?.inhalt.map((a) => (
                <TableRow key={a.id}>
                  <TableCell><Link className="font-medium underline-offset-4 hover:underline" to={`/antraege/${a.id}`}>{a.antragstellerName}</Link></TableCell>
                  <TableCell className="text-right">{alsEuro(a.kreditbetrag)}</TableCell><TableCell>{a.ibanMaske ?? "fehlt"}</TableCell>
                </TableRow>
              ))}
            </TableBody>
          </Table>
        </CardContent>
      </Card>
    </>
  );
}
