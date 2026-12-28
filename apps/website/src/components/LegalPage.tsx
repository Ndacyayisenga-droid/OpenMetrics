import type { ReactNode } from "react";

/**
 * A legal page. Until counsel has approved its text (#401), it says that the text is being prepared and what it
 * will cover, so nobody mistakes a draft for the agreed terms.
 */
export function LegalPage({ title, covers, children }: { title: string; covers: string[]; children?: ReactNode }) {
  return (
    <main id="main" className="container prose">
      <h1>{title}</h1>
      <p className="notice" role="note">
        This page is being prepared. Its text is reviewed by counsel and published here before paid plans start.
      </p>
      <h2>What it will cover</h2>
      <ul>
        {covers.map((item) => (
          <li key={item}>{item}</li>
        ))}
      </ul>
      {children}
    </main>
  );
}
