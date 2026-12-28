import { connection } from "next/server";
import { siteConfig } from "@/lib/config";

/** Sends to the dashboard's sign-in page, which offers to create an account (`APP_URL`, read at request time). */
export async function GET(): Promise<Response> {
  // At request time, so that one image serves every environment; without it the build would bake in its own.
  await connection();
  return Response.redirect(`${siteConfig().appUrl}/login`, 307);
}
