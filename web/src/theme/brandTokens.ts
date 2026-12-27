/**
 * POCK master-brand tokens (logo/pock_brand_identity_app_implementation_guide.md).
 * Internal identifiers (localStorage keys, API field names) keep their legacy
 * `pocketnode` names for compatibility — only the visible brand changed.
 */
export const PockBrand = {
  name: "POCK",
  colors: {
    bluePrimary: "#2563EB",
    blueDeep: "#0A1A44",
    white: "#FFFFFF",
    black: "#000000",
    surfaceDark: "#09090B",
    surfaceLight: "#F8FAFC",
    borderLight: "#E2E8F0",
    textMuted: "#64748B",
  },
  gradient: {
    colors: ["#2563EB", "#0A1A44"] as const,
    start: { x: 0, y: 0 },
    end: { x: 1, y: 1 },
  },
  spacing: {
    xs: 8,
    sm: 16,
    md: 24,
    lg: 32,
    touchTarget: 48,
  },
} as const;

export type PockAppVariant = "agent" | "client" | "gallery" | "movie";

export const PockVariantNames: Record<PockAppVariant, string> = {
  agent: "Pock Agent",
  client: "Pock Client",
  gallery: "Pock Gallery",
  movie: "Pock Reel",
};
