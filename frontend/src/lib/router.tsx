import { useEffect, useState, type AnchorHTMLAttributes } from "react";

/**
 * Ein sehr kleiner Router (ohne Zusatzbibliothek): Er liest den Pfad aus der Adresszeile und reagiert auf
 * Vor/Zurück. Vergleich: In Angular oder React Router macht das eine Bibliothek, hier genügt die History-API.
 */
export function usePfad(): string {
  const [pfad, setPfad] = useState(window.location.pathname);
  useEffect(() => {
    const aktualisiere = () => setPfad(window.location.pathname);
    window.addEventListener("popstate", aktualisiere);
    window.addEventListener("navigation", aktualisiere);
    return () => {
      window.removeEventListener("popstate", aktualisiere);
      window.removeEventListener("navigation", aktualisiere);
    };
  }, []);
  return pfad;
}

export function gehezu(ziel: string): void {
  window.history.pushState({}, "", ziel);
  window.dispatchEvent(new Event("navigation"));
}

export function Link({ to, onClick, ...rest }: { to: string } & AnchorHTMLAttributes<HTMLAnchorElement>) {
  return (
    <a
      href={to}
      onClick={(e) => {
        onClick?.(e);
        if (e.metaKey || e.ctrlKey || e.shiftKey || e.button !== 0) return; // neuer Tab etc. bleibt erhalten
        e.preventDefault();
        gehezu(to);
      }}
      {...rest}
    />
  );
}
