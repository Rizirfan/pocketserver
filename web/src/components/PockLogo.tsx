import { useId } from "react";
import { PockBrand, type PockAppVariant } from "../theme/brandTokens";

interface PockLogoProps {
  variant: PockAppVariant;
  theme?: "color" | "mono";
  size?: number;
  className?: string;
}

/**
 * POCK "O" mark (viewBox 0 0 100 100, outer ring r=32 stroke=14) with the
 * per-app inner glyph. Color theme = blue-gradient tile + white mark;
 * mono = mark only in currentColor.
 */
export function PockLogo({ variant, theme = "color", size = 64, className = "" }: PockLogoProps) {
  const isColor = theme === "color";
  const gradId = useId().replace(/[^a-zA-Z0-9]/g, "");
  const stroke = isColor ? PockBrand.colors.white : "currentColor";

  return (
    <div
      className={className}
      style={{
        width: size,
        height: size,
        borderRadius: Math.round(size * 0.22),
        display: "inline-flex",
        alignItems: "center",
        justifyContent: "center",
        flex: "0 0 auto",
        background: isColor
          ? `linear-gradient(135deg, ${PockBrand.colors.bluePrimary}, ${PockBrand.colors.blueDeep})`
          : "transparent",
        color: isColor ? PockBrand.colors.white : PockBrand.colors.black,
      }}
      aria-label={`POCK ${variant} logo`}
    >
      <svg viewBox="0 0 100 100" width={size * 0.72} height={size * 0.72} role="img">
        {isColor && (
          <defs>
            <linearGradient id={gradId} x1="0" y1="0" x2="1" y2="1">
              <stop offset="0%" stopColor={PockBrand.colors.bluePrimary} />
              <stop offset="100%" stopColor={PockBrand.colors.blueDeep} />
            </linearGradient>
          </defs>
        )}
        <circle cx="50" cy="50" r="32" fill="none" stroke={stroke} strokeWidth="14" />
        {variant === "agent" && (
          <path
            d="M50 34 C50 44, 56 50, 66 50 C56 50, 50 56, 50 66 C50 56, 44 50, 34 50 C44 50, 50 44, 50 34 Z"
            fill={stroke}
          />
        )}
        {variant === "client" && (
          <>
            <path
              d="M40 50 L58 40 M40 50 L58 60"
              stroke={stroke}
              strokeWidth="4"
              strokeLinecap="round"
            />
            <circle cx="40" cy="50" r="5" fill={stroke} />
            <circle cx="58" cy="40" r="5" fill={stroke} />
            <circle cx="58" cy="60" r="5" fill={stroke} />
          </>
        )}
        {variant === "gallery" && (
          <circle
            cx="50"
            cy="50"
            r="14"
            fill="none"
            stroke={stroke}
            strokeWidth="3"
            strokeDasharray="10 4"
          />
        )}
        {variant === "movie" && (
          <path
            d="M44 38 L64 50 L44 62 Z"
            fill={stroke}
            stroke={stroke}
            strokeWidth="3"
            strokeLinejoin="round"
          />
        )}
      </svg>
    </div>
  );
}
