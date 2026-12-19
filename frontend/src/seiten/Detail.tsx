import { useEffect, useRef, useState } from "react";
import { FehlerAnzeige, Laden, Seitenkopf, StatusBadge } from "@/components/Bausteine";
import { Alert, AlertDescription, AlertTitle } from "@/components/ui/alert";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { Input } from "@/components/ui/input";
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from "@/components/ui/table";
import { api, ApiFehler } from "@/lib/api";
import { aktuelleAnmeldung } from "@/lib/auth";
import { alsDatumZeit, alsEuro, alsProzent } from "@/lib/format";
import { AKTION_TEXT, hatRolle, moeglicheAktionen, STATUS_TEXT } from "@/lib/rechte";
import { Link } from "@/lib/router";
import type { AntragStatus, Auszahlung, Pruefungsergebnis } from "@/lib/typen";
import { useLaden } from "@/lib/useLaden";

export function Detail({ id }: { id: string }) {
  const rollen = aktuelleAnmeldung()?.rollen ?? [];
  const antrag = useLaden(() => api.antrag(id), [id]);
  const historie = useLaden(() => api.historie(id), [id]);
  const auszahlung = useLaden(() => api.auszahlung(id), [id]);
  const [kommentar, setKommentar] = useState("");
  const [aktionFehler, setAktionFehler] = useState<ApiFehler | null>(null);
  const [pruefung, setPruefung] = useState<Pruefungsergebnis | null>(null);
  const [arbeitet, setArbeitet] = useState(false);
  // Pro Antrag ein Idempotency-Key für die Auszahlung: Ein zweiter Klick (oder eine Wiederholung nach einem
  // Netzwerkfehler) fordert nicht ein zweites Mal an, sondern liefert dieselbe Auszahlung.
  const auszahlungsSchluessel = useRef(crypto.randomUUID());

  const a = antrag.daten;
  const z: Auszahlung | null = auszahlung.daten;
  const alles = () => { void antrag.neuLaden(); void historie.neuLaden(); void auszahlung.neuLaden(); };

  // Solange die Auszahlung beim Worker liegt, regelmäßig nachsehen (der Worker läuft alle paar Sekunden).
  useEffect(() => {
    if (z?.status !== "ANGEFORDERT") return;
    const timer = setInterval(alles, 2000);
    return () => clearInterval(timer);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [z?.status]);

  async function wechsle(ziel: AntragStatus) {
    if (!a) return;
    setArbeitet(true);
    setAktionFehler(null);
    try {
      // Die zuletzt gelesene Version geht als If-Match mit: Hat jemand den Antrag zwischenzeitlich geändert, gibt es 412.
      await api.statuswechsel(id, a.version, ziel, kommentar);
      setKommentar("");
      alles();
    } catch (e) {
      setAktionFehler(e instanceof ApiFehler ? e : new ApiFehler(0, "Fehler", String(e)));
      if (e instanceof ApiFehler && (e.status === 412 || e.status === 409)) alles();
    } finally {
      setArbeitet(false);
    }
  }

  async function pruefe() {
    setAktionFehler(null);
    try { setPruefung(await api.pruefung(id)); } catch (e) { setAktionFehler(e as ApiFehler); }
  }

  async function zahleAus() {
    setArbeitet(true);
    setAktionFehler(null);
    try {
      await api.fordereAuszahlungAn(id, auszahlungsSchluessel.current);
      alles();
    } catch (e) {
      setAktionFehler(e instanceof ApiFehler ? e : new ApiFehler(0, "Fehler", String(e)));
    } finally {
      setArbeitet(false);
    }
  }

  if (antrag.fehler) return <FehlerAnzeige fehler={antrag.fehler} />;
  if (!a) return <Laden />;

  const aktionen = moeglicheAktionen(a.status, rollen).filter((s) => s !== "AUSGEZAHLT");
  const darfAuszahlen = hatRolle(rollen, "FOERDERBANK_FREIGEBER") && a.status === "BEWILLIGT" && !z && a.ibanMaske;

  return (
    <>
      <Seitenkopf titel={a.antragstellerName}>
        <StatusBadge status={a.status} />
        <Button variant="outline" asChild><Link to={`/antraege/${id}/tilgungsplan`}>Tilgungsplan</Link></Button>
        <Button variant="outline" asChild><Link to={`/audit?antrag=${id}`}>Audit</Link></Button>
      </Seitenkopf>
      <FehlerAnzeige fehler={aktionFehler} />

      <div className="grid gap-4 md:grid-cols-2">
        <Card>
          <CardHeader><CardTitle>Antragsdaten</CardTitle></CardHeader>
          <CardContent>
            <dl className="grid grid-cols-[auto_1fr] gap-x-4 gap-y-1 text-sm">
              <dt className="text-muted-foreground">Hausbank</dt><dd>{a.hausbankId}</dd>
              <dt className="text-muted-foreground">Programm</dt><dd>{a.foerderprogramm ?? "–"}</dd>
              <dt className="text-muted-foreground">Zinssatz</dt><dd>{alsProzent(a.sollzinsProzent)}</dd>
              <dt className="text-muted-foreground">Kreditbetrag</dt><dd>{alsEuro(a.kreditbetrag)}</dd>
              <dt className="text-muted-foreground">Laufzeit</dt><dd>{a.laufzeitJahre} Jahre (davon {a.tilgungsfreieJahre} tilgungsfrei)</dd>
              <dt className="text-muted-foreground">Rechtsform</dt><dd>{a.rechtsform}</dd>
              <dt className="text-muted-foreground">Branche</dt><dd>{a.branche}</dd>
              <dt className="text-muted-foreground">Bundesland</dt><dd>{a.bundesland}</dd>
              <dt className="text-muted-foreground">Mitarbeitende</dt><dd>{a.mitarbeiterAnzahl}</dd>
              <dt className="text-muted-foreground">Jahresumsatz</dt><dd>{alsEuro(a.jahresumsatz)}</dd>
              <dt className="text-muted-foreground">Verwendungszweck</dt><dd>{a.verwendungszweck}</dd>
              <dt className="text-muted-foreground">IBAN</dt><dd data-testid="iban">{a.ibanMaske ?? "nicht hinterlegt"}</dd>
              <dt className="text-muted-foreground">Angelegt</dt><dd>{alsDatumZeit(a.erstelltAm)}</dd>
            </dl>
          </CardContent>
        </Card>

        <div className="space-y-4">
          <Card>
            <CardHeader><CardTitle>Förderprüfung</CardTitle></CardHeader>
            <CardContent>
              <Button variant="outline" onClick={pruefe}>Förderregeln prüfen</Button>
              {pruefung && (
                <div className="mt-3 text-sm" data-testid="pruefung">
                  <p className="mb-2 font-medium">{pruefung.foerderfaehig ? "Förderfähig" : "Nicht förderfähig"}</p>
                  <ul className="space-y-1">
                    {pruefung.regelergebnisse.map((r) => (
                      <li key={r.regelName}>
                        <Badge variant={r.erfuellt ? "secondary" : "destructive"}>{r.erfuellt ? "erfüllt" : "nicht erfüllt"}</Badge>{" "}
                        <strong>{r.regelName}</strong>: {r.begruendung}
                      </li>
                    ))}
                  </ul>
                </div>
              )}
            </CardContent>
          </Card>

          {aktionen.length > 0 && (
            <Card>
              <CardHeader><CardTitle>Bearbeiten</CardTitle></CardHeader>
              <CardContent className="space-y-3">
                <Input aria-label="Kommentar" placeholder="Kommentar (optional)" maxLength={500} value={kommentar} onChange={(e) => setKommentar(e.target.value)} />
                <div className="flex flex-wrap gap-2">
                  {aktionen.map((s) => (
                    <Button key={s} variant={s === "ABGELEHNT" || s === "ZURUECKGEZOGEN" ? "outline" : "default"} disabled={arbeitet} onClick={() => wechsle(s)}>
                      {AKTION_TEXT[s] ?? STATUS_TEXT[s]}
                    </Button>
                  ))}
                </div>
              </CardContent>
            </Card>
          )}

          {(a.status === "BEWILLIGT" || a.status === "AUSGEZAHLT" || z) && (
            <Card>
              <CardHeader><CardTitle>Auszahlung</CardTitle></CardHeader>
              <CardContent className="space-y-2 text-sm">
                {z ? (
                  <>
                    <p>Status: <Badge data-testid="auszahlung-status">{z.status}</Badge> (Versuche: {z.versuche})</p>
                    <p>Betrag: {alsEuro(z.betrag)} auf {z.ibanMaske}</p>
                    {z.zahlungsreferenz && <p>Referenz: <span data-testid="zahlungsreferenz">{z.zahlungsreferenz}</span></p>}
                    {z.status === "ANGEFORDERT" && <p className="text-muted-foreground">Die Zahlung wird vom Hintergrund-Worker ausgeführt …</p>}
                    {z.status === "FEHLGESCHLAGEN" && (
                      <Alert variant="destructive"><AlertTitle>Auszahlung fehlgeschlagen</AlertTitle>
                        <AlertDescription>Alle Versuche sind gescheitert. Der Antrag bleibt bewilligt.</AlertDescription></Alert>
                    )}
                  </>
                ) : darfAuszahlen ? (
                  <Button disabled={arbeitet} onClick={zahleAus}>Auszahlung anfordern</Button>
                ) : (
                  <p className="text-muted-foreground">
                    {a.status === "BEWILLIGT" && !a.ibanMaske ? "Ohne IBAN kann nicht ausgezahlt werden." : "Noch keine Auszahlung angefordert."}
                  </p>
                )}
              </CardContent>
            </Card>
          )}
        </div>
      </div>

      <Card className="mt-4">
        <CardHeader><CardTitle>Verlauf</CardTitle></CardHeader>
        <CardContent>
          <Table>
            <TableHeader><TableRow>
              <TableHead>Nr.</TableHead><TableHead>Zeitpunkt</TableHead><TableHead>Von</TableHead><TableHead>Nach</TableHead><TableHead>Bearbeiter</TableHead><TableHead>Kommentar</TableHead>
            </TableRow></TableHeader>
            <TableBody>
              {historie.daten?.map((h) => (
                <TableRow key={h.id}>
                  <TableCell>{h.lfdNr}</TableCell><TableCell>{alsDatumZeit(h.zeitpunkt)}</TableCell>
                  <TableCell>{h.vonStatus ? STATUS_TEXT[h.vonStatus] : "–"}</TableCell>
                  <TableCell>{STATUS_TEXT[h.nachStatus]}</TableCell><TableCell>{h.bearbeiter}</TableCell><TableCell>{h.kommentar ?? ""}</TableCell>
                </TableRow>
              ))}
            </TableBody>
          </Table>
        </CardContent>
      </Card>
    </>
  );
}
