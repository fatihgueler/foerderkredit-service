const euro = new Intl.NumberFormat("de-DE", { style: "currency", currency: "EUR" });
const datumZeit = new Intl.DateTimeFormat("de-DE", { dateStyle: "short", timeStyle: "medium" });

export const alsEuro = (betrag: number) => euro.format(betrag);
export const alsDatumZeit = (iso: string) => datumZeit.format(new Date(iso));
export const alsProzent = (wert: number) => `${wert.toLocaleString("de-DE", { minimumFractionDigits: 2, maximumFractionDigits: 3 })} %`;
