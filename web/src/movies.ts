// Ported from android/movies/.../MovieModels.kt (MovieMetadataParser + MovieProgressStore).
export interface MovieItem {
  name: string;
  rawTitle: string;
  ext: string;
  sizeBytes: number;
  mtimeMs: number;
  cleanTitle: string;
  year: number | null;
  badges: string[];
  language: string | null;
}
export interface MovieProgress { positionMs: number; durationMs: number; updatedAtMs: number; fraction: number; }

const sitePrefixRegex = /^(www\.[a-z0-9.-]+|[a-z0-9-]+\.(com|de|org|net|cc|to|mx|in|ws))[\s._-]+/i;
const yearRegex = /\b(19\d{2}|20\d{2})\b/;
const noiseCutRegex = /\b(1080p|720p|480p|2160p|4k|hdr10\+?|hdrip|web-?dl|webrip|bluray|brrip|dvdrip|hq|hd|x264|x265|hevc|h\.?264|h\.?265|avc|10bit|dd5\.?1|ddp5\.?1|ac3|eac3|dts|aac|esub|sub|multi|dual|\d+kbps|\d+(\.\d+)?gb|\d+mb)\b/i;
const languageRegex = /\b(Tamil|Telugu|Hindi|Malayalam|Kannada|English|Korean|Japanese|Spanish|French)\b/i;

export function parseMovie(name: string, fallbackTitle: string, ext: string, sizeBytes: number, mtimeMs: number): MovieItem {
  let base = name.slice(0, name.lastIndexOf(".") > 0 ? name.lastIndexOf(".") : undefined);
  if (name.lastIndexOf(".") <= 0) base = name;
  base = base.replace(sitePrefixRegex, "").replace(/[._-]+/g, " ").replace(/\s+/g, " ").trim();
  const yearMatch = base.match(yearRegex);
  const year = yearMatch ? parseInt(yearMatch[1], 10) : null;
  const langMatch = base.match(languageRegex);
  const lang = langMatch ? langMatch[1].charAt(0).toUpperCase() + langMatch[1].slice(1).toLowerCase() : null;
  let title = base;
  if (yearMatch && (yearMatch.index ?? 0) > 1) title = base.slice(0, yearMatch.index).trim();
  else { const n = base.match(noiseCutRegex); if (n && (n.index ?? 0) > 1) title = base.slice(0, n.index).trim(); }
  title = title.replace(/^[\s\-(\[\]]+|[\s\-(\[\]]+$/g, "").trim() || fallbackTitle || base || name;
  const lower = name.toLowerCase();
  const badges: string[] = [];
  if (lower.includes("2160p") || lower.includes("4k")) badges.push("4K");
  else if (lower.includes("1080p")) badges.push("1080P");
  else if (lower.includes("720p")) badges.push("720P");
  else if (lower.includes("480p")) badges.push("480P");
  if (ext) badges.push(ext.toUpperCase());
  if (lower.includes("ddp5") || lower.includes("eac3")) badges.push("DD+ 5.1");
  else if (lower.includes("dd5") || lower.includes("ac3")) badges.push("DD 5.1");
  else if (lower.includes("dts")) badges.push("DTS");
  if (lower.includes("aac")) badges.push("AAC");
  if (lower.includes("hevc") || lower.includes("x265") || lower.includes("h265")) badges.push("HEVC");
  else if (lower.includes("x264") || lower.includes("h264")) badges.push("x264");
  if (lower.includes("esub") || lower.includes("sub")) badges.push("ESub");
  return { name, rawTitle: fallbackTitle, ext: ext.toLowerCase(), sizeBytes, mtimeMs, cleanTitle: title, year, badges: [...new Set(badges)], language: lang };
}

interface RawMovie { name: string; title?: string; ext?: string; size?: number; mtime?: number; }
export async function fetchMovies(serverUrl: string): Promise<MovieItem[]> {
  const base = serverUrl.replace(/\/+$/, "");
  const res = await fetch(`${base}/api/v1/movies`, { cache: "no-store" });
  if (!res.ok) throw new Error(`HTTP ${res.status}`);
  const arr = (await res.json()) as RawMovie[];
  return arr.map((m) => parseMovie(m.name, m.title ?? m.name, m.ext ?? m.name.split(".").pop() ?? "", m.size ?? 0, m.mtime ?? 0));
}
export function movieStreamUrl(serverUrl: string, name: string): string {
  return `${serverUrl.replace(/\/+$/, "")}/api/v1/movies/stream?name=${encodeURIComponent(name)}`;
}

// localStorage-backed progress (Android used SharedPreferences "pocketnode_movies_progress").
const KEY = "pocketnode_movies_progress";
function loadMap(): Record<string, MovieProgress> { try { return JSON.parse(localStorage.getItem(KEY) || "{}"); } catch { return {}; } }
function saveMap(m: Record<string, MovieProgress>) { try { localStorage.setItem(KEY, JSON.stringify(m)); } catch {} }
export const MovieProgressStore = {
  get(name: string): MovieProgress | null { return loadMap()[name] ?? null; },
  save(name: string, positionMs: number, durationMs: number) {
    if (!name || durationMs <= 0) return;
    const map = loadMap();
    if (positionMs < 5000 || positionMs > durationMs * 0.95) { delete map[name]; saveMap(map); return; }
    map[name] = { positionMs, durationMs, updatedAtMs: Date.now(), fraction: Math.min(1, positionMs / durationMs) };
    saveMap(map);
  },
  loadAll(names: string[]): Map<string, MovieProgress> {
    const map = loadMap(); const out = new Map<string, MovieProgress>();
    names.forEach((n) => { const p = map[n]; if (p) out.set(n, p); }); return out;
  },
};
export function posterGradient(name: string): string {
  const grads = ["linear-gradient(155deg,#1d4ed8,#0f172a)", "linear-gradient(155deg,#2557d6,#0b1220)", "linear-gradient(155deg,#0e7490,#0f172a)", "linear-gradient(155deg,#334155,#0b0f17)", "linear-gradient(155deg,#1e3a8a,#111827)"];
  let h = 0; for (let i = 0; i < name.length; i++) h = (h * 31 + name.charCodeAt(i)) | 0;
  return grads[Math.abs(h) % grads.length];
}
