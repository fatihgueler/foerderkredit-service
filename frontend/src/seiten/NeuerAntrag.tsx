import { useRef, useState, type FormEvent } from "react";
import { FehlerAnzeige, Laden, Seitenkopf } from "@/components/Bausteine";
import { Button } from "@/components/ui/button";
import { Card, CardContent } from "@/components/ui/card";
import { Input } from "@/components/ui/input";
import { Label } from "@/components/ui/label";
import { Textarea } from "@/components/ui/textarea";
import { api, ApiFehler } from "@/lib/api";
import { alsProzent } from "@/lib/format";
import { gehezu } from "@/lib/router";
import { useLaden } from "@/lib/useLaden";

// Die Werte entsprechen den Enums im Backend (Rechtsform, Branche, Bundesland). Einige Branchen sind laut Förderregeln
// ausgeschlossen: Das ist gewollt, die Prüfung im Backend zeigt es dann an.
const RECHTSFORMEN = ["EINZELUNTERNEHMEN", "GMBH", "UG", "GBR", "PRIVATPERSON"];
const BRANCHEN = ["HANDWERK", "HANDEL", "INDUSTRIE", "DIENSTLEISTUNG", "LANDWIRTSCHAFT", "GASTRONOMIE", "GLUECKSSPIEL", "WAFFEN"];

const BUNDESLAENDER = [
  "BADEN_WUERTTEMBERG", "BAYERN", "BERLIN", "BRANDENBURG", "BREMEN", "HAMBURG", "HESSEN", "MECKLENBURG_VORPOMMERN",
  "NIEDERSACHSEN", "NORDRHEIN_WESTFALEN", "RHEINLAND_PFALZ", "SAARLAND", "SACHSEN", "SACHSEN_ANHALT",
  "SCHLESWIG_HOLSTEIN", "THUERINGEN",
];
const auswahlKlasse = "h-9 w-full rounded-md border bg-background px-3 text-sm";

function Eingabe({ name, label, meldung, typ = "text", ...rest }:
  { name: string; label: string; meldung?: string; typ?: string } & Record<string, unknown>) {
  return (
    <div className="space-y-1">
      <Label htmlFor={name}>{label}</Label>
      <Input id={name} name={name} type={typ} required={name !== "iban"} aria-invalid={!!meldung} {...rest} />
      {meldung && <p className="text-sm text-destructive">{meldung}</p>}
    </div>
  );
}

function Auswahl({ name, label, werte, meldung }: { name: string; label: string; werte: string[]; meldung?: string }) {
  return (
    <div className="space-y-1">
      <Label htmlFor={name}>{label}</Label>
      <select id={name} name={name} required className={auswahlKlasse} defaultValue={werte[0]}>
        {werte.map((w) => <option key={w} value={w}>{w}</option>)}
      </select>
      {meldung && <p className="text-sm text-destructive">{meldung}</p>}
    </div>
  );
}

export function NeuerAntrag() {
  const programme = useLaden(() => api.foerderprogramme(), []);
  const [fehler, setFehler] = useState<ApiFehler | null>(null);
  const [sendet, setSendet] = useState(false);
  // Der Idempotency-Key bleibt gleich, solange sich die Eingabe nicht ändert: Ein Doppelklick oder ein erneuter
  // Versuch nach einem Netzwerkfehler legt dann keinen zweiten Antrag an. Bei jeder Änderung gibt es einen neuen.
  const schluessel = useRef(crypto.randomUUID());
  const neuerSchluessel = () => { schluessel.current = crypto.randomUUID(); };

  async function absenden(e: FormEvent<HTMLFormElement>) {
    e.preventDefault();
    const f = new FormData(e.currentTarget);
    const text = (name: string) => String(f.get(name) ?? "").trim();
    const zahl = (name: string) => Number(text(name).replace(",", "."));
    setSendet(true);
    setFehler(null);
    try {
      const antrag = await api.legeAn({
        antragstellerName: text("antragstellerName"),
        rechtsform: text("rechtsform"),
        branche: text("branche"),
        bundesland: text("bundesland"),
        mitarbeiterAnzahl: zahl("mitarbeiterAnzahl"),
        jahresumsatz: zahl("jahresumsatz"),
        kreditbetrag: zahl("kreditbetrag"),
        laufzeitJahre: zahl("laufzeitJahre"),
        tilgungsfreieJahre: zahl("tilgungsfreieJahre"),
        foerderprogramm: text("foerderprogramm"),
        verwendungszweck: text("verwendungszweck"),
        iban: text("iban") || undefined,
      }, schluessel.current);
      neuerSchluessel();
      gehezu(`/antraege/${antrag.id}`);
    } catch (err) {
      setFehler(err instanceof ApiFehler ? err : new ApiFehler(0, "Fehler", String(err)));
      setSendet(false);
    }
  }

  const feld = (name: string) => fehler?.felder[name];
  if (programme.laedt && !programme.daten) return <Laden />;
  return (
    <>
      <Seitenkopf titel="Neuer Förderkredit-Antrag" />
      <FehlerAnzeige fehler={fehler} />
      <Card><CardContent className="pt-6">
        <form onSubmit={absenden} onChange={neuerSchluessel} className="grid gap-4 md:grid-cols-2" noValidate={false}>
          <Eingabe meldung={feld("antragstellerName")} name="antragstellerName" label="Antragsteller (Firma)" maxLength={200} />
          <div className="space-y-1">
            <Label htmlFor="foerderprogramm">Förderprogramm</Label>
            <select id="foerderprogramm" name="foerderprogramm" required className={auswahlKlasse}>
              {programme.daten?.map((p) => (
                <option key={p.code} value={p.code}>{p.name} ({alsProzent(p.zinssatzProzent)}, bis {p.hoechstbetrag.toLocaleString("de-DE")} €, {p.minLaufzeitJahre}–{p.maxLaufzeitJahre} J.)</option>
              ))}
            </select>
            {feld("foerderprogramm") && <p className="text-sm text-destructive">{feld("foerderprogramm")}</p>}
          </div>
          <Auswahl meldung={feld("rechtsform")} name="rechtsform" label="Rechtsform" werte={RECHTSFORMEN} />
          <Auswahl meldung={feld("branche")} name="branche" label="Branche" werte={BRANCHEN} />
          <Auswahl meldung={feld("bundesland")} name="bundesland" label="Bundesland" werte={BUNDESLAENDER} />
          <Eingabe meldung={feld("mitarbeiterAnzahl")} name="mitarbeiterAnzahl" label="Mitarbeitende" typ="number" min={0} defaultValue={10} />
          <Eingabe meldung={feld("jahresumsatz")} name="jahresumsatz" label="Jahresumsatz (€)" typ="number" min={0} step="0.01" defaultValue={1000000} />
          <Eingabe meldung={feld("kreditbetrag")} name="kreditbetrag" label="Kreditbetrag (€)" typ="number" min={0.01} step="0.01" defaultValue={100000} />
          <Eingabe meldung={feld("laufzeitJahre")} name="laufzeitJahre" label="Laufzeit (Jahre)" typ="number" min={1} max={50} defaultValue={10} />
          <Eingabe meldung={feld("tilgungsfreieJahre")} name="tilgungsfreieJahre" label="Tilgungsfreie Jahre" typ="number" min={0} max={50} defaultValue={1} />
          <div className="md:col-span-2 space-y-1">
            <Label htmlFor="verwendungszweck">Verwendungszweck</Label>
            <Textarea id="verwendungszweck" name="verwendungszweck" required maxLength={500} defaultValue="Anschaffung einer Maschine" />
            {feld("verwendungszweck") && <p className="text-sm text-destructive">{feld("verwendungszweck")}</p>}
          </div>
          <div className="md:col-span-2">
            <Eingabe meldung={feld("iban")} name="iban" label="IBAN für die Auszahlung (optional, wird verschlüsselt gespeichert)" placeholder="DE89 3704 0044 0532 0130 00" />
          </div>
          <div className="md:col-span-2 flex gap-2">
            <Button type="submit" disabled={sendet}>{sendet ? "Wird gesendet …" : "Antrag anlegen"}</Button>
            <Button type="button" variant="outline" onClick={() => gehezu("/")}>Abbrechen</Button>
          </div>
        </form>
      </CardContent></Card>
    </>
  );
}
