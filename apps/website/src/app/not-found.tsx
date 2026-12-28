import Link from "next/link";

/** The page for an unknown address. */
export default function NotFound() {
  return (
    <main id="main" className="container prose">
      <h1>Page not found</h1>
      <p>This page doesn&apos;t exist. It may have moved.</p>
      <p>
        <Link href="/">Go to the home page</Link>
      </p>
    </main>
  );
}
