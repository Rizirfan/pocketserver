import { useEffect, useState } from "react";
import { Download, X } from "lucide-react";
import type { PocketNodeClient } from "../api";
import type { FileItem } from "../types";

interface Props {
  client: PocketNodeClient;
  file: FileItem;
  onDownload: (file: FileItem) => void;
  onClose: () => void;
}

export function formatBytes(bytes: number): string {
  if (bytes < 1024) return `${bytes} B`;
  const kb = bytes / 1024;
  if (kb < 1024) return `${kb.toFixed(1)} KB`;
  const mb = kb / 1024;
  if (mb < 1024) return `${mb.toFixed(1)} MB`;
  return `${(mb / 1024).toFixed(2)} GB`;
}

export function FilePreviewModal({ client, file, onDownload, onClose }: Props) {
  const [streamUrl, setStreamUrl] = useState<string | null>(null);
  const [textBody, setTextBody] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);

  const [mediaFailed, setMediaFailed] = useState(false);
  const lower = file.name.toLowerCase();
  const ext = lower.split(".").pop() ?? "";
  const mime = file.mime_type.toLowerCase();
  // Extension fallbacks cover files the server stored as octet-stream.
  const isImage =
    mime.startsWith("image/") || ["jpg", "jpeg", "png", "gif", "webp", "bmp", "avif"].includes(ext);
  const isVideoFile =
    mime.startsWith("video/") || ["mp4", "webm", "mov", "m4v", "3gp", "ogv"].includes(ext);
  const isAudioFile =
    mime.startsWith("audio/") || ["mp3", "wav", "ogg", "oga", "flac", "m4a", "aac"].includes(ext);
  const isPdf = mime === "application/pdf" || lower.endsWith(".pdf");
  const isText =
    file.mime_type.startsWith("text/") ||
    lower.endsWith(".json") ||
    lower.endsWith(".md") ||
    lower.endsWith(".csv") ||
    lower.endsWith(".log") ||
    lower.endsWith(".xml");

  useEffect(() => {
    let active = true;
    setError(null);
    setStreamUrl(null);
    setTextBody(null);
    setMediaFailed(false);

    if (!isImage && !isPdf && !isText && !isVideoFile && !isAudioFile) return;

    // Stream video/audio/images/PDF directly over HTTP Range instead of
    // buffering the entire file into browser RAM as a Blob.
    if (isImage || isVideoFile || isAudioFile || isPdf) {
      try {
        setStreamUrl(client.getStreamUrl(file.id, true));
      } catch (err) {
        if (active) setError(err instanceof Error ? err.message : "Failed to build preview URL");
      }
      return;
    }

    client
      .fetchFileBlob(file.id, true)
      .then(async (blob) => {
        if (!active) return;
        const text = await blob.slice(0, 256 * 1024).text();
        if (active) setTextBody(text);
      })
      .catch((err) => {
        if (active) setError(err instanceof Error ? err.message : "Failed to load preview");
      });

    return () => {
      active = false;
    };
  }, [client, file.id, isImage, isPdf, isText, isVideoFile, isAudioFile]);

  return (
    <div className="modal-backdrop" onClick={onClose}>
      <div className="modal" onClick={(e) => e.stopPropagation()}>
        <div className="topbar">
          <div>
            <strong>{file.name}</strong>
            <div className="muted">
              {formatBytes(file.size_bytes)} • {file.mime_type}
            </div>
          </div>
          <div style={{ display: "flex", gap: 8 }}>
            <button className="btn" onClick={() => onDownload(file)}>
              <Download size={15} /> Download
            </button>
            <button className="btn" onClick={onClose} aria-label="Close">
              <X size={15} />
            </button>
          </div>
        </div>
        <div className="modal-body">
          {error && <div className="badge badge-err">{error}</div>}
          {!error && !mediaFailed && (isImage || isPdf || isVideoFile || isAudioFile) && !streamUrl && (
            <p className="muted">Loading preview…</p>
          )}
          {!error && !mediaFailed && isImage && streamUrl && (
            <img
              src={streamUrl}
              alt={file.name}
              decoding="async"
              style={{ maxWidth: "100%", maxHeight: "70vh", display: "block", margin: "0 auto" }}
              onError={() => setMediaFailed(true)}
            />
          )}
          {!error && !mediaFailed && isVideoFile && streamUrl && (
            <video
              src={streamUrl}
              controls
              autoPlay
              preload="metadata"
              playsInline
              style={{ width: "100%", maxHeight: "70vh", display: "block", background: "#000" }}
              onError={() => setMediaFailed(true)}
            />
          )}
          {!error && !mediaFailed && isAudioFile && streamUrl && (
            <audio
              src={streamUrl}
              controls
              preload="metadata"
              style={{ width: "100%" }}
              onError={() => setMediaFailed(true)}
            />
          )}
          {!error && isPdf && streamUrl && (
            <iframe title={file.name} src={streamUrl} style={{ width: "100%", height: "70vh", border: "1px solid var(--border)" }} />
          )}
          {!error && isText && textBody !== null && (
            <pre
              style={{
                margin: 0,
                padding: 12,
                background: "var(--surface-2)",
                borderRadius: 6,
                overflowX: "auto",
                fontSize: 12,
                lineHeight: 1.5,
              }}
            >
              {textBody}
            </pre>
          )}
          {(mediaFailed || (!isImage && !isPdf && !isText && !isVideoFile && !isAudioFile)) && (
            <div style={{ padding: 24, textAlign: "center" }}>
              <p className="muted">
                {mediaFailed
                  ? "This file can't be previewed in the browser. Download it to view it in your default app."
                  : `Preview is not supported for this format (${file.mime_type}). Download it to view it in your default app.`}
              </p>
              <p className="muted">SHA-256: {file.sha256}</p>
              <button className="btn btn-primary" onClick={() => onDownload(file)}>
                <Download size={15} /> Download File
              </button>
            </div>
          )}
        </div>
      </div>
    </div>
  );
}
