import type { Metadata } from "next";
import type { ReactNode } from "react";
import "@fontsource-variable/sofia-sans";
import "@fontsource-variable/sofia-sans-condensed";
import "./globals.css";

export const metadata: Metadata = { title: { default: "Contact support", template: "%s | Ticket agent" } };

export default function Layout({ children }: { children: ReactNode }) {
  return (
    <html lang="en">
      <body>{children}</body>
    </html>
  );
}
