import type { Metadata } from "next";
import { Desk } from "@/components/Desk";

export const metadata: Metadata = { title: "Tickets" };

export default function Page() {
  return <Desk />;
}
