import { clsx, type ClassValue } from "clsx";
import { twMerge } from "tailwind-merge";

/** Fügt CSS-Klassen zusammen; spätere Tailwind-Klassen überschreiben frühere (shadcn-Standard). */
export function cn(...inputs: ClassValue[]) {
  return twMerge(clsx(inputs));
}
