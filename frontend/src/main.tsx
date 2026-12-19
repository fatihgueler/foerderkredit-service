import { StrictMode } from "react";
import { createRoot } from "react-dom/client";
import { App } from "./App";
import { initialisiereAnmeldung } from "./lib/auth";
import "./index.css";

const wurzel = createRoot(document.getElementById("root")!);

// Erst anmelden (Weiterleitung zu Keycloak bzw. Code gegen Token tauschen), dann die Oberfläche zeigen.
initialisiereAnmeldung()
  .then((angemeldet) => {
    if (angemeldet) wurzel.render(<StrictMode><App /></StrictMode>);
  })
  .catch((fehler: Error) => {
    wurzel.render(<p role="alert" className="p-6 text-red-700">{fehler.message}</p>);
  });
