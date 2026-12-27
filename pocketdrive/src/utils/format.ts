export function formatBytes(bytes: number): string {
  if (!Number.isFinite(bytes) || bytes <= 0) return '0 B';
  const units = ['B', 'KB', 'MB', 'GB', 'TB'];
  let idx = 0;
  let val = bytes;
  while (val >= 1024 && idx < units.length - 1) {
    val /= 1024;
    idx += 1;
  }
  return idx === 0 ? `${Math.round(val)} B` : `${val.toFixed(val >= 10 ? 1 : 2)} ${units[idx]}`;
}

export function formatDurationMs(ms: number): string {
  const sec = Math.max(0, Math.floor(ms / 1000));
  const h = Math.floor(sec / 3600);
  const m = Math.floor((sec % 3600) / 60);
  const s = sec % 60;
  const pad = (n: number) => String(n).padStart(2, '0');
  return h > 0 ? `${h}:${pad(m)}:${pad(s)}` : `${pad(m)}:${pad(s)}`;
}

export function formatShortDate(isoOrMs: string | number): string {
  if (typeof isoOrMs === 'number') {
    if (!isoOrMs) return '';
    return new Date(isoOrMs).toLocaleDateString();
  }
  if (!isoOrMs) return '';
  return isoOrMs.slice(0, 10);
}

export function getExtension(filename: string): string {
  const dot = filename.lastIndexOf('.');
  if (dot <= 0 || dot === filename.length - 1) return '';
  return filename.slice(dot + 1).toLowerCase();
}

export type FileCategory =
  | 'image'
  | 'video'
  | 'audio'
  | 'pdf'
  | 'json'
  | 'csv'
  | 'text'
  | 'zip'
  | 'other';

const IMAGE_EXTS = new Set(['jpg', 'jpeg', 'png', 'webp', 'gif', 'bmp', 'heic', 'heif']);
const VIDEO_EXTS = new Set(['mp4', 'mkv', 'webm', 'mov', 'avi', 'm4v', '3gp', 'ts']);
const AUDIO_EXTS = new Set(['mp3', 'm4a', 'aac', 'flac', 'ogg', 'opus', 'wav', 'wma']);
const TEXT_EXTS = new Set([
  'txt', 'md', 'markdown', 'log', 'ini', 'cfg', 'conf', 'env', 'yml', 'yaml',
  'xml', 'html', 'htm', 'css', 'js', 'jsx', 'ts', 'tsx', 'py', 'rs', 'kt',
  'java', 'c', 'cpp', 'h', 'sh', 'sql', 'toml', 'gradle',
]);

export function classifyFile(name: string, mimeType = ''): FileCategory {
  const ext = getExtension(name);
  const mime = mimeType.toLowerCase();
  if (IMAGE_EXTS.has(ext) || mime.startsWith('image/')) return 'image';
  if (VIDEO_EXTS.has(ext) || mime.startsWith('video/')) return 'video';
  if (AUDIO_EXTS.has(ext) || mime.startsWith('audio/')) return 'audio';
  if (ext === 'pdf' || mime === 'application/pdf') return 'pdf';
  if (ext === 'json' || mime === 'application/json') return 'json';
  if (ext === 'csv' || ext === 'tsv' || mime === 'text/csv') return 'csv';
  if (ext === 'zip' || mime === 'application/zip' || mime === 'application/x-zip-compressed') return 'zip';
  if (TEXT_EXTS.has(ext) || mime.startsWith('text/')) return 'text';
  return 'other';
}

export function isEditableText(name: string, mimeType = ''): boolean {
  const cat = classifyFile(name, mimeType);
  return cat === 'text' || cat === 'json' || cat === 'csv';
}

export function parseCsvRows(raw: string): string[][] {
  const lines = raw.replace(/\r\n/g, '\n').replace(/\r/g, '\n').split('\n').filter((l) => l.length > 0);
  const delimiter = lines[0]?.includes('\t') && !lines[0]?.includes(',') ? '\t' : ',';
  return lines.slice(0, 300).map((line) => {
    const cells: string[] = [];
    let current = '';
    let inQuotes = false;
    for (let i = 0; i < line.length; i++) {
      const ch = line[i];
      if (ch === '"') {
        if (inQuotes && line[i + 1] === '"') {
          current += '"';
          i++;
        } else {
          inQuotes = !inQuotes;
        }
      } else if (ch === delimiter && !inQuotes) {
        cells.push(current);
        current = '';
      } else {
        current += ch;
      }
    }
    cells.push(current);
    return cells;
  });
}

export function normalizeEndpoint(raw: string): string | null {
  const trimmed = raw.trim();
  if (!trimmed) return null;
  const withScheme = /^https?:\/\//i.test(trimmed) ? trimmed : `http://${trimmed}`;
  try {
    const u = new URL(withScheme);
    return u.origin;
  } catch {
    return null;
  }
}

export function parsePairingInput(raw: string): {
  endpoint?: string;
  pairToken?: string;
  serverName?: string;
  fingerprint?: string;
} | null {
  const text = raw.trim();
  if (!text) return null;
  if (text.startsWith('{')) {
    try {
      const obj = JSON.parse(text) as Record<string, unknown>;
      const ep = normalizeEndpoint(String(obj.server_url ?? obj.endpoint ?? obj.url ?? ''));
      if (!ep) return null;
      return {
        endpoint: ep,
        pairToken: typeof obj.pair_token === 'string' ? obj.pair_token : typeof obj.token === 'string' ? obj.token : undefined,
        serverName: typeof obj.server_name === 'string' ? obj.server_name : undefined,
        fingerprint: typeof obj.certificate_fingerprint === 'string' ? obj.certificate_fingerprint : undefined,
      };
    } catch {
      return null;
    }
  }
  if (text.startsWith('pocketnode://') || text.startsWith('pock://')) {
    try {
      const u = new URL(text.replace(/^pocketnode:|^pock:/i, 'https:'));
      const ep = normalizeEndpoint(u.searchParams.get('server') ?? u.searchParams.get('url') ?? '');
      if (!ep) return null;
      return {
        endpoint: ep,
        pairToken: u.searchParams.get('token') ?? u.searchParams.get('pair_token') ?? undefined,
        serverName: u.searchParams.get('name') ?? undefined,
        fingerprint: u.searchParams.get('fp') ?? undefined,
      };
    } catch {
      return null;
    }
  }
  const ep = normalizeEndpoint(text);
  return ep ? { endpoint: ep } : null;
}
