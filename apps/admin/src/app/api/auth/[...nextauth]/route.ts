import type { NextRequest } from "next/server";
import { handlers } from "@/auth";
import { fixturesEnabled } from "@/lib/config";

// Auth.js endpoints: sign-in redirect, OIDC callback, sign-out, session. Not served in fixture mode.
const notFound = () => new Response(null, { status: 404 });

export function GET(request: NextRequest) {
  return fixturesEnabled() ? notFound() : handlers.GET(request);
}

export function POST(request: NextRequest) {
  return fixturesEnabled() ? notFound() : handlers.POST(request);
}
