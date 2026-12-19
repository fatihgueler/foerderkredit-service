import type { ReactNode } from "react";
import { Alert, AlertDescription, AlertTitle } from "@/components/ui/alert";
import { Badge } from "@/components/ui/badge";
import { ApiFehler } from "@/lib/api";
import { STATUS_TEXT } from "@/lib/rechte";
import type { AntragStatus } from "@/lib/typen";

const STATUS_FARBE: Record<AntragStatus, string> = {
  EINGEREICHT: "bg-slate-200 text-slate-900",
  IN_PRUEFUNG: "bg-blue-100 text-blue-900",
  RUECKFRAGE: "bg-amber-100 text-amber-900",
  WARTET_AUF_FREIGABE: "bg-violet-100 text-violet-900",
  BEWILLIGT: "bg-emerald-100 text-emerald-900",
  ABGELEHNT: "bg-red-100 text-red-900",
  ZURUECKGEZOGEN: "bg-slate-100 text-slate-700",
  AUSGEZAHLT: "bg-emerald-600 text-white",
};

export function StatusBadge({ status }: { status: AntragStatus }) {
  return (
    <Badge variant="outline" className={`border-transparent ${STATUS_FARBE[status]}`} data-testid="status">
      {STATUS_TEXT[status]}
    </Badge>
  );
}

export function FehlerAnzeige({ fehler }: { fehler: ApiFehler | null }) {
  if (!fehler) return null;
  return (
    <Alert variant="destructive" role="alert" className="mb-4">
      <AlertTitle>{fehler.titel}</AlertTitle>
      <AlertDescription>
        <p>{fehler.message}</p>
        {fehler.verstoesse.length > 0 && (
          <ul className="mt-1 list-disc pl-5">
            {fehler.verstoesse.map((v) => <li key={v}>{v}</li>)}
          </ul>
        )}
      </AlertDescription>
    </Alert>
  );
}

export function Seitenkopf({ titel, children }: { titel: string; children?: ReactNode }) {
  return (
    <div className="mb-6 flex items-center justify-between gap-4">
      <h1 className="text-2xl font-semibold">{titel}</h1>
      <div className="flex gap-2">{children}</div>
    </div>
  );
}

export function Laden() {
  return <p className="text-muted-foreground" aria-live="polite">Wird geladen …</p>;
}
