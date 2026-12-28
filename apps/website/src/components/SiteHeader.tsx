import Link from "next/link";

/** The site's top bar: the name, the main pages and the sign-up link. */
export function SiteHeader() {
  return (
    <header className="site-header">
      <div className="container header-inner">
        <Link href="/" className="brand">
          Open Metrics
        </Link>
        <nav aria-label="Main">
          <ul className="nav-list">
            <li>
              <Link href="/features">Features</Link>
            </li>
            <li>
              <Link href="/pricing">Pricing</Link>
            </li>
            <li>
              <a href="/docs">Docs</a>
            </li>
            <li>
              <Link href="/status">Status</Link>
            </li>
            <li>
              <a href="/signup" className="button button-small">
                Sign up
              </a>
            </li>
          </ul>
        </nav>
      </div>
    </header>
  );
}
