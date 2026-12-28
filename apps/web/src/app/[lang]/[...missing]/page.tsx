import { notFound } from "next/navigation";

/**
 * Catches every address no other page matches, so unknown URLs show `[lang]/not-found` inside the root layout,
 * in the visitor's language, instead of Next's unstyled default.
 */
export default function Missing(): never {
  notFound();
}
