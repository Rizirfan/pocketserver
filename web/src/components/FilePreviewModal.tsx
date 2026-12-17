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
  const [blobUrl, setBlobUrl] = useState<string | null>(null);
  const [textBody, setTextBody] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);

  const lower = file.name.toLowerCase();
  const isImage = file.mime_type.startsWith("image/");
  const isPdf = file.mime_type === "application/pdf" || lower.endsWith(".pdf");
  const isText =
    file.mime_type.startsWith("text/") ||
    lower.endsWith(".json") ||
    lower.endsWith(".md") ||
    lower.endsWith(".csv") ||
    lower.endsWith(".log") ||
    lower.endsWith(".xml");

  useEffect(() => {
    let active = true;
    let urlToRevoke: string | null = null;
    setError(null);
    setBlobUrl(null);
    setTextBody(null);

    if (!isImage && !isPdf && !isText) return;

    client
      .fetchFileBlob(file.id, true)
      .then(async (blob) => {
        if (!active) return;
        if (isText) {
          const text = await blob.slice(0, 256 * 1024).text();
          if (active) setTextBody(text);
        } else {
          urlToRevoke = URL.createObjectURL(blob);
          setBlobUrl(urlToRevoke);
        }
      })
      .catch((err) => {
        if (active) setError(err instanceof Error ? err.message : "Failed to load preview");
      });

    return () => {
      active = false;
      if (urlToRevoke) URL.revokeObjectURL(urlToRevoke);
    };
  }, [client, file.id, isImage, isPdf, isText]);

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
          {!error && isImage && blobUrl && (
            <img src={blobUrl} alt={file.name} style={{ maxWidth: "100%", maxHeight: "70vh", display: "block", margin: "0 auto" }} />
          )}
          {!error && isPdf && blobUrl && (
            <iframe title={file.name} src={blobUrl} style={{ width: "100%", height: "70vh", border: "1px solid var(--border)" }} />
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
          {!isImage && !isPdf && !isText && (
            <div style={{ padding: 24, textAlign: "center" }}>
              <p className="muted">Preview is not supported for this format ({file.mime_type}).</p>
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
