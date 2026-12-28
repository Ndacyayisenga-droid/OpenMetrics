"use server";
/** Sign-in and sign-out of the staff session (src/auth.ts). */
import { redirect } from "next/navigation";
import { signIn, signOut } from "@/auth";
import { fixturesEnabled } from "@/lib/config";

export async function signInStaff(): Promise<void> {
  if (fixturesEnabled()) redirect("/");
  await signIn("zitadel", { redirectTo: "/" });
}

export async function signOutStaff(): Promise<void> {
  if (fixturesEnabled()) redirect("/");
  await signOut({ redirectTo: "/login" });
}
