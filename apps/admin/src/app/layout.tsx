import type { Metadata } from "next";
import "./globals.css";

export const metadata: Metadata = {
  title: { default: "Open Metrics staff", template: "%s · Open Metrics staff" },
  robots: { index: false, follow: false },
};

export default function RootLayout({ children }: Readonly<{ children: React.ReactNode }>) {
  return (
    <html lang="en">
      <body>{children}</body>
    </html>
  );
}
