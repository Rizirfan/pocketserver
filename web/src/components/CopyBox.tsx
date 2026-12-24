import { useState } from "react";
import { Check, Copy } from "lucide-react";

interface Props {
  label?: string;
  value: string;
}

async function copyText(text: string): Promise<boolean> {
  try {
    if (navigator.clipboard && window.isSecureContext) {
      await navigator.clipboard.writeText(text);
      return true;
    }
  } catch {
    // Fallback below for plain HTTP LAN origins (e.g. http://192.168.1.50:8443)
  }
  try {
    const ta = document.createElement("textarea");
    ta.value = text;
    ta.style.position = "fixed";
    ta.style.opacity = "0";
    document.body.appendChild(ta);
    ta.focus();
    ta.select();
    const ok = document.execCommand("copy");
    document.body.removeChild(ta);
    return ok;
  } catch {
    return false;
  }
}

export function CopyBox({ label, value }: Props) {
  const [copied, setCopied] = useState(false);

  const onCopy = async () => {
    const ok = await copyText(value);
    if (ok) {
      setCopied(true);
      window.setTimeout(() => setCopied(false), 1500);
    }
  };

  return (
    <div
      style={{
        display: "flex",
        alignItems: "center",
        justifyContent: "space-between",
        gap: 10,
        padding: "8px 10px",
        borderRadius: 8,
        border: "1px solid var(--border)",
        background: "var(--surface-2)",
        maxWidth: 460,
      }}
    >
      <div style={{ minWidth: 0, flex: 1 }}>
        {label && (
          <div style={{ fontSize: 10, opacity: 0.65, marginBottom: 2, textTransform: "uppercase", letterSpacing: 0.4 }}>
            {label}
          </div>
        )}
        <div
          style={{
            fontFamily: "ui-monospace, SFMono-Regular, Menlo, monospace",
            fontSize: 12,
            wordBreak: "break-all",
            whiteSpace: "normal",
          }}
        >
          {value}
        </div>
      </div>
      <button
        type="button"
        className="btn"
        onClick={onCopy}
        aria-label={copied ? "Copied" : `Copy ${label ?? "value"}`}
        style={{
          padding: "5px 9px",
          fontSize: 11,
          display: "inline-flex",
          alignItems: "center",
          gap: 4,
          flexShrink: 0,
        }}
      >
        {copied ? <Check size={13} /> : <Copy size={13} />}
        <span>{copied ? "Copied" : "Copy"}</span>
      </button>
    </div>
  );
}
