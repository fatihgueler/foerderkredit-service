import type { ReactNode } from "react";
import { Button } from "@/components/ui/button";
import { abmelden, aktuelleAnmeldung } from "@/lib/auth";
import { hatRolle } from "@/lib/rechte";
import { Link, usePfad } from "@/lib/router";
import { Audit } from "@/seiten/Audit";
import { Dashboard } from "@/seiten/Dashboard";
import { Detail } from "@/seiten/Detail";
import { Freigabe } from "@/seiten/Freigabe";
import { NeuerAntrag } from "@/seiten/NeuerAntrag";
import { TilgungsplanSeite } from "@/seiten/TilgungsplanSeite";

function Seite({ pfad }: { pfad: string }): ReactNode {
  if (pfad === "/") return <Dashboard />;
  if (pfad === "/neu") return <NeuerAntrag />;
  if (pfad === "/freigabe") return <Freigabe />;
  if (pfad === "/audit") return <Audit />;
  const tilgung = pfad.match(/^\/antraege\/([0-9a-f-]{36})\/tilgungsplan$/);
  if (tilgung) return <TilgungsplanSeite id={tilgung[1]} />;
  const detail = pfad.match(/^\/antraege\/([0-9a-f-]{36})$/);
  if (detail) return <Detail id={detail[1]} />;
  return <p>Seite nicht gefunden. <Link className="underline" to="/">Zur Übersicht</Link></p>;
}

export function App() {
  const pfad = usePfad();
  const anmeldung = aktuelleAnmeldung();
  const rollen = anmeldung?.rollen ?? [];

  return (
    <div className="min-h-screen bg-slate-50">
      <header className="border-b bg-white">
        <nav className="mx-auto flex max-w-6xl items-center gap-4 px-4 py-3" aria-label="Hauptmenü">
          <Link to="/" className="font-semibold">Förderkredit-Portal <span className="text-xs font-normal text-muted-foreground">(Demo, alle Daten erfunden)</span></Link>
          <Link to="/" className="text-sm hover:underline">Anträge</Link>
          {hatRolle(rollen, "FOERDERBANK_SACHBEARBEITER", "FOERDERBANK_FREIGEBER") && <Link to="/freigabe" className="text-sm hover:underline">Freigabe</Link>}
          <Link to="/audit" className="text-sm hover:underline">Audit</Link>
          <span className="ml-auto text-sm text-muted-foreground" data-testid="benutzer">
            {anmeldung?.benutzername} ({rollen.join(", ") || "keine Rolle"})
          </span>
          <Button variant="outline" size="sm" onClick={abmelden}>Abmelden</Button>
        </nav>
      </header>
      <main className="mx-auto max-w-6xl px-4 py-6"><Seite pfad={pfad} /></main>
    </div>
  );
}
