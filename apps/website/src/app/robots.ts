import type { MetadataRoute } from "next";

/** Every page may be indexed. */
export default function robots(): MetadataRoute.Robots {
  return { rules: { userAgent: "*", allow: "/" } };
}
