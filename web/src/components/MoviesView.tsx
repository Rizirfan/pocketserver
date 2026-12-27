import { useCallback, useEffect, useMemo, useRef, useState } from "react";
import { Clapperboard, Download, ExternalLink, Play, RefreshCw, Search, X } from "lucide-react";
import { fetchMovies, movieStreamUrl, MovieProgressStore, posterGradient, type MovieItem, type MovieProgress } from "../movies";
import { formatBytes } from "./FilePreviewModal";

// On desktop (Electron preload) this launches VLC with the stream URL;
// in a browser it just opens the URL in a new tab.
export function openExternalPlayer(url: string) {
  const bridge = (window as any).pockDesktop?.openExternalPlayer ?? (window as any).pocketnodeDesktop?.openExternalPlayer;
  if (typeof bridge === "function") void bridge(url);
  else window.open(url, "_blank", "noreferrer");
}

// Desktop port of android/movies (MoviesAppScreen + CinemaPlayerScreen):
// hero, Continue Watching, poster grid, search, details, resume playback.
// MKV/AC3 may not decode in Chromium — "Open in VLC" hands the same stream
// URL to the OS default player (Electron intercepts via shell.openExternal).
export function MoviesView({ serverUrl }: { serverUrl: string }) {
  const [movies, setMovies] = useState<MovieItem[]>([]);
  const [progress, setProgress] = useState<Map<string, MovieProgress>>(new Map());
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [query, setQuery] = useState("");
  const [selected, setSelected] = useState<MovieItem | null>(null);
  const [playing, setPlaying] = useState<{ movie: MovieItem; startMs: number } | null>(null);

  const load = useCallback(async () => {
    setLoading(true);
    try {
      const items = await fetchMovies(serverUrl);
      setMovies(items); setProgress(MovieProgressStore.loadAll(items.map((i) => i.name))); setError(null);
    } catch (e) { setError(`Cannot reach ${serverUrl} (${e instanceof Error ? e.message : "offline"})`); }
    finally { setLoading(false); }
  }, [serverUrl]);
  useEffect(() => { void load(); }, [load]);

  const filtered = useMemo(() => {
    const q = query.trim().toLowerCase(); if (!q) return movies;
    return movies.filter((m) => m.cleanTitle.toLowerCase().includes(q) || m.name.toLowerCase().includes(q) || m.language?.toLowerCase().includes(q) || m.badges.some((b) => b.toLowerCase().includes(q)));
  }, [movies, query]);
  const continueWatching = useMemo(() => movies.filter((m) => (progress.get(m.name)?.positionMs ?? 0) >= 5000).sort((a, b) => (progress.get(b.name)?.updatedAtMs ?? 0) - (progress.get(a.name)?.updatedAtMs ?? 0)), [movies, progress]);

  const play = (m: MovieItem, restart = false) => { setSelected(null); setPlaying({ movie: m, startMs: restart ? 0 : progress.get(m.name)?.positionMs ?? 0 }); };
  const saveProgress = (m: MovieItem, posMs: number, durMs: number) => { MovieProgressStore.save(m.name, posMs, durMs); setProgress(MovieProgressStore.loadAll(movies.map((i) => i.name))); };

  if (playing) return <CinemaPlayer serverUrl={serverUrl} movie={playing.movie} startMs={playing.startMs} onSave={saveProgress} onClose={() => { setPlaying(null); void load(); }} />;

  const featured = !query && movies[0] ? movies[0] : null;
  return (
    <div className="movies-wrap">
      <div className="panel" style={{ display: "flex", gap: 10, alignItems: "center", flexWrap: "wrap" }}>
        <Clapperboard size={20} color="var(--blue)" />
        <strong style={{ fontSize: 16 }}>Movies</strong>
        <span className="badge badge-info">{loading ? "Connecting…" : `${movies.length} ready · ${serverUrl}`}</span>
        <span style={{ flex: 1, minWidth: 180, display: "flex", alignItems: "center", gap: 6, maxWidth: 420 }}>
          <Search size={15} color="var(--muted)" />
          <input className="input" value={query} onChange={(e) => setQuery(e.target.value)} placeholder="Search title, language, 1080P, DD 5.1…" />
        </span>
        <button className="btn" onClick={() => void load()}><RefreshCw size={14} /> Refresh</button>
      </div>

      {error && <div className="badge badge-err" style={{ padding: "10px 14px" }}>{error} — is Pock Agent started on the server phone, on the same Wi-Fi/LAN?</div>}
      {!loading && !error && movies.length === 0 && (
        <div className="panel movies-empty"><Clapperboard size={40} color="var(--blue)" /><strong>No movies found yet</strong>
          <span className="muted">Add .mkv, .mp4, or .mov files to PocketNode/Movies on your server phone.</span></div>
      )}

      {featured && (
        <section className="movie-hero" style={{ background: posterGradient(featured.name) }}>
          <span className="movie-hero-tag">Featured Movie</span>
          <h2>{featured.cleanTitle}</h2>
          <div className="muted" style={{ color: "#e2e8f0" }}>{[featured.year, featured.language, formatBytes(featured.sizeBytes), featured.badges.slice(0, 3).join(" · ")].filter(Boolean).join(" • ")}</div>
          <div style={{ display: "flex", gap: 8, marginTop: 14, flexWrap: "wrap" }}>
            <button className="btn btn-primary" onClick={() => play(featured)}><Play size={15} /> {progress.has(featured.name) ? "Resume" : "Play"}</button>
            <button className="btn" onClick={() => setSelected(featured)}>Details</button>
          </div>
        </section>
      )}

      {!query && continueWatching.length > 0 && (
        <><h3 className="movies-h">Continue Watching <span className="muted">({continueWatching.length})</span></h3>
          <div className="movie-row">{continueWatching.map((m) => <PosterCard key={m.name} m={m} p={progress.get(m.name)} onClick={() => play(m)} />)}</div></>
      )}

      <h3 className="movies-h">{query ? "Search Results" : "All Movies"} <span className="muted">({filtered.length})</span></h3>
      <div className="movie-grid">
        {filtered.map((m) => <PosterCard key={m.name} m={m} p={progress.get(m.name)} wide onClick={() => setSelected(m)} />)}
      </div>

      {selected && (
        <div className="modal-backdrop" onClick={() => setSelected(null)}>
          <div className="modal" onClick={(e) => e.stopPropagation()}>
            <div className="topbar"><div><strong>{selected.cleanTitle}</strong><div className="muted">{[selected.year, selected.language, formatBytes(selected.sizeBytes)].filter(Boolean).join(" • ")}</div></div>
              <button className="btn" onClick={() => setSelected(null)} aria-label="Close"><X size={15} /></button></div>
            <div className="modal-body" style={{ display: "flex", flexDirection: "column", gap: 12 }}>
              <div style={{ display: "flex", gap: 6, flexWrap: "wrap" }}>{selected.badges.map((b) => <span key={b} className="badge badge-info">{b}</span>)}</div>
              {progress.get(selected.name) && <><div className="progress-track"><div className="progress-fill" style={{ width: `${Math.round((progress.get(selected.name)!.fraction) * 100)}%` }} /></div><span className="muted">{Math.round(progress.get(selected.name)!.fraction * 100)}% watched</span></>}
              <span className="muted" style={{ wordBreak: "break-all" }}>{selected.name}</span>
              <span className="muted">Tip: MKV files with DD 5.1 (AC3) audio may not decode in the built-in player — use “Open in VLC” for those.</span>
              <button className="btn btn-primary" onClick={() => play(selected)}><Play size={15} /> {progress.has(selected.name) ? "Resume Movie" : "Play Movie"}</button>
              {progress.has(selected.name) && <button className="btn" onClick={() => play(selected, true)}>Start Over</button>}
              <button className="btn" onClick={() => openExternalPlayer(movieStreamUrl(serverUrl, selected.name))}><ExternalLink size={14} /> Open in VLC / External Player</button>
              <a className="btn" href={movieStreamUrl(serverUrl, selected.name)} download={selected.name}><Download size={14} /> Save</a>
            </div>
          </div>
        </div>
      )}
    </div>
  );
}

function PosterCard({ m, p, onClick, wide }: { m: MovieItem; p?: MovieProgress; onClick: () => void; wide?: boolean }) {
  return (
    <article className={`movie-card${wide ? "" : " movie-card-row"}`} onClick={onClick}>
      <div className="movie-poster" style={{ background: posterGradient(m.name) }}>
        <div style={{ display: "flex", gap: 4 }}>{m.badges.slice(0, 2).map((b) => <span key={b} className="movie-badge">{b}</span>)}</div>
        <div className="movie-poster-title">{m.cleanTitle}</div>
        {p && <div className="progress-track movie-progress"><div className="progress-fill" style={{ width: `${Math.round(p.fraction * 100)}%` }} /></div>}
      </div>
      <div className="movie-card-info"><strong>{m.cleanTitle}</strong><span className="muted">{[m.year, formatBytes(m.sizeBytes)].filter(Boolean).join(" · ")}</span></div>
    </article>
  );
}

function CinemaPlayer({ serverUrl, movie, startMs, onSave, onClose }: { serverUrl: string; movie: MovieItem; startMs: number; onSave: (m: MovieItem, p: number, d: number) => void; onClose: () => void }) {
  const ref = useRef<HTMLVideoElement | null>(null);
  const [failed, setFailed] = useState(false);
  const url = movieStreamUrl(serverUrl, movie.name);
  useEffect(() => {
    const v = ref.current; if (!v) return;
    const seek = () => { if (startMs > 0 && v.duration) { try { v.currentTime = startMs / 1000; } catch {} } };
    v.addEventListener("loadedmetadata", seek); v.play().catch(() => {});
    const t = setInterval(() => { if (v && v.duration) onSave(movie, Math.round(v.currentTime * 1000), Math.round(v.duration * 1000)); }, 5000);
    return () => { clearInterval(t); if (v.duration) onSave(movie, Math.round(v.currentTime * 1000), Math.round(v.duration * 1000)); };
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);
  return (
    <div className="cinema-player">
      <div className="topbar" style={{ background: "#0b0f17", borderBottom: "1px solid #23304a" }}>
        <strong style={{ color: "#fff", overflow: "hidden", textOverflow: "ellipsis", whiteSpace: "nowrap" }}>{movie.cleanTitle}</strong>
        <span style={{ display: "flex", gap: 8 }}>
          <button className="btn" onClick={() => openExternalPlayer(url)}><ExternalLink size={14} /> VLC</button>
          <button className="btn" onClick={onClose}><X size={14} /> Close</button>
        </span>
      </div>
      {failed ? (
        <div style={{ color: "#fff", textAlign: "center", padding: 48, display: "flex", flexDirection: "column", gap: 12, alignItems: "center" }}>
          <p>This stream can’t be played by the built-in (Chromium) player — common for MKV/AC3.</p>
          <button className="btn btn-primary" onClick={() => openExternalPlayer(url)}><ExternalLink size={15} /> Open in VLC / External Player</button>
          <a className="btn" href={url} download={movie.name}><Download size={15} /> Save file</a>
        </div>
      ) : (
        <video ref={ref} src={url} controls autoPlay playsInline preload="auto" style={{ width: "100%", maxHeight: "calc(100vh - 160px)", background: "#000" }} onError={() => setFailed(true)} />
      )}
    </div>
  );
}
