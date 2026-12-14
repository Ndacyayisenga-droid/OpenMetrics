import type { NextRequest } from "next/server";
import { handlers } from "@/auth";
import { authMode } from "@/lib/auth/mode";

// Auth.js endpoints: sign-in redirect, OIDC callback, sign-out, session. Not served in fixture mode.
const notFound = () => new Response(null, { status: 404 });

export function GET(request: NextRequest) {
  return authMode() === "oidc" ? handlers.GET(request) : notFound();
}

export function POST(request: NextRequest) {
  return authMode() === "oidc" ? handlers.POST(request) : notFound();
}
