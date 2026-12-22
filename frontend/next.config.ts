import type { NextConfig } from "next";

// Production is static files served by the proxy. Data comes from the backend.
// During development (npm run dev) /api is forwarded to a running API.
const dev = process.env.NODE_ENV === "development";

const config: NextConfig = dev
  ? { rewrites: async () => [{ source: "/api/:path*", destination: `${process.env.API_URL ?? "http://localhost:8000"}/api/:path*` }] }
  : { output: "export" };

export default config;
