import type { Metadata } from "next";
import { signInStaff } from "@/lib/auth-actions";

export const metadata: Metadata = { title: "Sign in" };

export default function LoginPage() {
  return (
    <main className="login">
      <h1>Open Metrics staff</h1>
      <p>Sign in with your staff account and its second factor. Every action here is recorded.</p>
      <form action={signInStaff}>
        <button type="submit" className="primary">
          Sign in
        </button>
      </form>
    </main>
  );
}
