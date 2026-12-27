# POCK Brand Identity & App Suite Implementation Guide

## 1. Brand Overview
- **Master Brand:** `POCK` (shortened from *Pocket Gallery* / *PocketNode* ecosystem)
- **Color Palette:** Blue, White, and Black
- **Core Visual Motif:** A unified geometric **O** ring mark with distinct inner glyphs so each app in the suite is immediately recognizable on a home screen or dock.

## 2. App Suite Architecture
| App | Display Name | Inner `O` Mark Glyph | Primary Purpose |
| :--- | :--- | :--- | :--- |
| **Agent** | `Pock Agent` | 4-point sparkle node | Autonomous assistant / AI workflows |
| **Client** | `Pock Client` | 3 connected link nodes | Sync, transport, and node connection |
| **Gallery** | `Pock` / `Pock Gallery` | 6-blade camera aperture | Photo & visual library |
| **Movie** | `Pock Reel` / `Pock Movie` | Rounded play triangle | Video & cinema playback |
| **Drive** | `Pock Drive` | Inbox tray with status dot | File drive & storage |

## 3. Master Prompt for AI Coding & Design Tools
Copy and paste this prompt into your coding assistant or design generator to scaffold the identity and code:

> Implement the unified **POCK** (PocketNode ecosystem) brand identity, design tokens, and dynamic **"O" logo system** across this app.
>
> **Brand Architecture:**
> - Master Brand: `POCK` (bold geometric wordmark)
> - Variants:
>   1. `agent` — `O` ring with a 4-point sparkle node
>   2. `client` — `O` ring with 3 connected link nodes
>   3. `gallery` — `O` ring with a 6-blade camera aperture
>   4. `movie` — `O` ring with a rounded play triangle
>   5. `drive` — `O` ring with an inbox tray and status dot
>
> **Color Identity (Blue, White, Black):**
> - Primary Blue Gradient: `#2563EB` -> `#0A1A44`
> - Pure White: `#FFFFFF`
> - True Black / Obsidian: `#000000` / `#09090B`
> - Slate Accents: `#E2E8F0` (borders/highlights), `#64748B` (muted labels)
>
> **Layout & UI Rules:**
> - Apple-inspired minimalist elevation with subtle frosted highlights on app icons.
> - 8px spacing scale (`8, 16, 24, 32`) and `48px` minimum touch targets.
> - No decorative clutter or scroll-triggered fade-in animations.
>
> **Deliverables:**
> 1. `src/theme/brandTokens.ts` with light/dark tokens and gradient config.
> 2. A reusable `<PockLogo variant="..." theme="color" | "mono" size={...} />` component using `viewBox="0 0 100 100"` and outer ring stroke width `14`.
> 3. Splash screen centering the `O` mark above the `POCK` wordmark.
> 4. Matching app icon foreground/background assets for iOS and Android.

## 4. Design Tokens (`src/theme/brandTokens.ts`)
```ts
export const PockBrand = {
  name: 'POCK',
  colors: {
    bluePrimary: '#2563EB',
    blueDeep: '#0A1A44',
    white: '#FFFFFF',
    black: '#000000',
    surfaceDark: '#09090B',
    surfaceLight: '#F8FAFC',
    borderLight: '#E2E8F0',
    textMuted: '#64748B',
  },
  gradient: {
    colors: ['#2563EB', '#0A1A44'] as const,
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

export type PockAppVariant = 'agent' | 'client' | 'gallery' | 'movie' | 'drive';
```

## 5. Unified SVG `O` Mark Geometry
Keep the outer ring consistent across all four variants (`viewBox="0 0 100 100"`, outer stroke width `14`) and swap only the inner glyph:

```xml
<svg viewBox="0 0 100 100" xmlns="http://www.w3.org/2000/svg">
  <!-- Base O Ring -->
  <circle cx="50" cy="50" r="32" fill="none" stroke="currentColor" stroke-width="14" />

  <!-- Agent: Sparkle Node -->
  <path
    d="M50 34 C50 44, 56 50, 66 50 C56 50, 50 56, 50 66 C50 56, 44 50, 34 50 C44 50, 50 44, 50 34 Z"
    fill="currentColor"
  />

  <!-- Client: Connected Nodes -->
  <path d="M40 50 L58 40 M40 50 L58 60" stroke="currentColor" stroke-width="4" stroke-linecap="round" />
  <circle cx="40" cy="50" r="5" fill="currentColor" />
  <circle cx="58" cy="40" r="5" fill="currentColor" />
  <circle cx="58" cy="60" r="5" fill="currentColor" />

  <!-- Gallery: Aperture Ring -->
  <circle
    cx="50"
    cy="50"
    r="14"
    fill="none"
    stroke="currentColor"
    stroke-width="3"
    stroke-dasharray="10 4"
  />

  <!-- Movie: Play Triangle -->
  <path
    d="M44 38 L64 50 L44 62 Z"
    fill="currentColor"
    stroke="currentColor"
    stroke-width="3"
    stroke-linejoin="round"
  />

  <!-- Drive: Inbox Tray (cavity + dot knocked out) -->
  <path
    fill-rule="evenodd"
    fill="currentColor"
    d="M38 44H62Q64.5 44 65 46.5L66.8 53Q67 62 61 62.5H39Q33 62 33.2 53L35 46.5Q35.5 44 38 44Z M38.8 46.3H61.2Q62.8 46.3 63.2 48L64 52.5H57.5Q56 55.8 50 55.8Q44 55.8 42.5 52.5H36L36.8 48Q37.2 46.3 38.8 46.3Z M62.1 58.8a1.6 1.6 0 1 1-3.2 0a1.6 1.6 0 1 1 3.2 0Z"
  />
</svg>
```

## 6. React / Web Component Example (`src/components/PockLogo.tsx`)
```tsx
import React from 'react';
import { PockBrand, type PockAppVariant } from '../theme/brandTokens';

interface PockLogoProps {
  variant: PockAppVariant;
  theme?: 'color' | 'mono';
  size?: number;
  className?: string;
}

export const PockLogo: React.FC<PockLogoProps> = ({
  variant,
  theme = 'color',
  size = 64,
  className = '',
}) => {
  const isColor = theme === 'color';

  return (
    <div
      className={className}
      style={{
        width: size,
        height: size,
        borderRadius: Math.round(size * 0.22),
        display: 'inline-flex',
        alignItems: 'center',
        justifyContent: 'center',
        background: isColor
          ? `linear-gradient(135deg, ${PockBrand.colors.bluePrimary}, ${PockBrand.colors.blueDeep})`
          : 'transparent',
        color: isColor ? PockBrand.colors.white : PockBrand.colors.black,
      }}
      aria-label={`POCK ${variant} logo`}
    >
      <svg
        viewBox="0 0 100 100"
        width={size * 0.72}
        height={size * 0.72}
        role="img"
      >
        <circle
          cx="50"
          cy="50"
          r="32"
          fill="none"
          stroke="currentColor"
          strokeWidth="14"
        />
        {variant === 'agent' && (
          <path
            d="M50 34 C50 44, 56 50, 66 50 C56 50, 50 56, 50 66 C50 56, 44 50, 34 50 C44 50, 50 44, 50 34 Z"
            fill="currentColor"
          />
        )}
        {variant === 'client' && (
          <>
            <path
              d="M40 50 L58 40 M40 50 L58 60"
              stroke="currentColor"
              strokeWidth="4"
              strokeLinecap="round"
            />
            <circle cx="40" cy="50" r="5" fill="currentColor" />
            <circle cx="58" cy="40" r="5" fill="currentColor" />
            <circle cx="58" cy="60" r="5" fill="currentColor" />
          </>
        )}
        {variant === 'gallery' && (
          <circle
            cx="50"
            cy="50"
            r="14"
            fill="none"
            stroke="currentColor"
            strokeWidth="3"
            strokeDasharray="10 4"
          />
        )}
        {variant === 'movie' && (
          <path
            d="M44 38 L64 50 L44 62 Z"
            fill="currentColor"
            stroke="currentColor"
            strokeWidth="3"
            strokeLinejoin="round"
          />
        )}
        {variant === 'drive' && (
          <path
            fillRule="evenodd"
            fill="currentColor"
            d="M38 44H62Q64.5 44 65 46.5L66.8 53Q67 62 61 62.5H39Q33 62 33.2 53L35 46.5Q35.5 44 38 44Z M38.8 46.3H61.2Q62.8 46.3 63.2 48L64 52.5H57.5Q56 55.8 50 55.8Q44 55.8 42.5 52.5H36L36.8 48Q37.2 46.3 38.8 46.3Z M62.1 58.8a1.6 1.6 0 1 1-3.2 0a1.6 1.6 0 1 1 3.2 0Z"
          />
        )}
      </svg>
    </div>
  );
};
```

## 7. Store & Icon Checklist
- Use a short label on the home screen (`Pock`, `Agent`, `Client`, `Reel`) and place `POCK` / `PocketNode` in the developer or subtitle field.
- Export adaptive icon backgrounds in the blue gradient (`#2563EB` -> `#0A1A44`) and foreground `O` marks in `#FFFFFF`.
- Verify contrast ratios for `#FFFFFF` on `#0A1A44` and `#000000` on `#FFFFFF`.