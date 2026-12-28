import { connection } from "next/server";
import { siteConfig } from "@/lib/config";

/** Sends to the documentation site (`DOCS_URL`, read at request time). */
export async function GET(): Promise<Response> {
  // At request time, so that one image serves every environment; without it the build would bake in its own.
  await connection();
  return Response.redirect(`${siteConfig().docsUrl}/`, 307);
}
