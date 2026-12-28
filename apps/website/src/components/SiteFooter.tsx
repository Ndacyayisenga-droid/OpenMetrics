import Link from "next/link";

/** Links to the legal pages, the documentation, support and the status page. */
export function SiteFooter() {
  return (
    <footer className="site-footer">
      <div className="container footer-inner">
        <p>Open Metrics: privacy-friendly website analytics, hosted in the EU.</p>
        <nav aria-label="Legal and help">
          <ul className="footer-list">
            <li>
              <Link href="/imprint">Imprint</Link>
            </li>
            <li>
              <Link href="/terms">Terms</Link>
            </li>
            <li>
              <Link href="/privacy">Privacy policy</Link>
            </li>
            <li>
              <Link href="/dpa">Data processing agreement</Link>
            </li>
            <li>
              <Link href="/subprocessors">Sub-processors</Link>
            </li>
            <li>
              <a href="/docs">Documentation</a>
            </li>
            <li>
              <Link href="/support">Support</Link>
            </li>
            <li>
              <Link href="/accessibility">Accessibility</Link>
            </li>
            <li>
              <Link href="/status">Status</Link>
            </li>
          </ul>
        </nav>
      </div>
    </footer>
  );
}
