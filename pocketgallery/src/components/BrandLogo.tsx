import React, { useId } from 'react';
import { StyleSheet, Text, View } from 'react-native';
import Svg, { Circle, Defs, G, LinearGradient, Path, Rect, Stop } from 'react-native-svg';
import { useAppTheme } from '@/theme/ThemeProvider';

export type BrandLogoVariant = 'mark' | 'wordmark' | 'primary' | 'stacked';
export type BrandLogoTone = 'auto' | 'light' | 'dark' | 'monochrome';
export type PockAppVariant = 'agent' | 'client' | 'gallery' | 'movie';

interface BrandLogoProps {
  variant?: BrandLogoVariant;
  tone?: BrandLogoTone;
  size?: number;
  subtitle?: string;
  /** Which POCK suite app this mark represents. Defaults to gallery. */
  appVariant?: PockAppVariant;
}

const BLUE = '#2563EB';
const DEEP = '#0A1A44';

function PockGlyph({ variant, color }: { variant: PockAppVariant; color: string }) {
  if (variant === 'agent') {
    return (
      <Path
        d="M50 34 C50 44, 56 50, 66 50 C56 50, 50 56, 50 66 C50 56, 44 50, 34 50 C44 50, 50 44, 50 34 Z"
        fill={color}
      />
    );
  }
  if (variant === 'client') {
    return (
      <G>
        <Path d="M40 50 L58 40 M40 50 L58 60" stroke={color} strokeWidth={4} strokeLinecap="round" />
        <Circle cx={40} cy={50} r={5} fill={color} />
        <Circle cx={58} cy={40} r={5} fill={color} />
        <Circle cx={58} cy={60} r={5} fill={color} />
      </G>
    );
  }
  if (variant === 'gallery') {
    return (
      <Circle
        cx={50}
        cy={50}
        r={14}
        fill="none"
        stroke={color}
        strokeWidth={3}
        strokeDasharray="10 4"
      />
    );
  }
  return (
    <Path
      d="M44 38 L64 50 L44 62 Z"
      fill={color}
      stroke={color}
      strokeWidth={3}
      strokeLinejoin="round"
    />
  );
}

/**
 * POCK "O" mark (guide: viewBox 0 0 100 100, outer ring r=32 stroke=14).
 * `color`/`mono` themes render the mark only; `auto`/`light`/`dark` render the
 * brand gradient tile behind a white mark for on-surface use.
 */
export function BrandMark({
  size = 40,
  tone = 'auto',
  appVariant = 'gallery',
}: {
  size?: number;
  tone?: BrandLogoTone;
  appVariant?: PockAppVariant;
}) {
  const { theme } = useAppTheme();
  const gid = useId().replace(/[^a-zA-Z0-9]/g, '');
  const isMono = tone === 'monochrome';
  const resolved = tone === 'auto' ? theme.mode : tone;
  const markColor = isMono ? (resolved === 'dark' ? '#FFFFFF' : '#0A1A44') : '#FFFFFF';

  return (
    <Svg width={size} height={size} viewBox="0 0 100 100" accessibilityLabel={`POCK ${appVariant} mark`}>
      {!isMono && (
        <Defs>
          <LinearGradient id={gid} x1="0" y1="0" x2="1" y2="1">
            <Stop offset="0%" stopColor={BLUE} />
            <Stop offset="100%" stopColor={DEEP} />
          </LinearGradient>
        </Defs>
      )}
      {!isMono && <Rect width={100} height={100} rx={22} fill={`url(#${gid})`} />}
      <G transform="translate(14 14) scale(0.72)">
        <Circle cx={50} cy={50} r={32} fill="none" stroke={markColor} strokeWidth={14} />
        <PockGlyph variant={appVariant} color={markColor} />
      </G>
    </Svg>
  );
}

export function BrandWordmark({
  fontSize = 20,
  label = 'Gallery',
}: {
  fontSize?: number;
  label?: string;
}) {
  const { theme } = useAppTheme();
  const accent = theme.mode === 'dark' ? '#5B8CFF' : BLUE;
  return (
    <Text
      style={[styles.wordmark, { fontSize, lineHeight: Math.round(fontSize * 1.2) }]}
      accessibilityRole="text"
      accessibilityLabel={`POCK ${label}`.trim()}
    >
      <Text style={{ color: theme.colors.textPrimary }}>POCK </Text>
      <Text style={{ color: accent }}>{label}</Text>
    </Text>
  );
}

export function BrandLogo({
  variant = 'primary',
  tone = 'auto',
  size = 38,
  subtitle,
  appVariant = 'gallery',
}: BrandLogoProps) {
  const { theme } = useAppTheme();

  if (variant === 'mark') {
    return <BrandMark size={size} tone={tone} appVariant={appVariant} />;
  }
  if (variant === 'wordmark') {
    return <BrandWordmark fontSize={Math.round(size * 0.62)} label="Gallery" />;
  }
  if (variant === 'stacked') {
    const tagline = subtitle ?? 'LIGHTWEIGHT • LOCAL • SECURE';
    return (
      <View style={styles.stacked}>
        <BrandMark size={size} tone={tone} appVariant={appVariant} />
        <View style={styles.stackedText}>
          <BrandWordmark fontSize={Math.round(size * 0.44)} label="Gallery" />
          <Text style={[styles.stackedTagline, { color: theme.colors.textSecondary }]}>{tagline}</Text>
        </View>
      </View>
    );
  }

  const label = subtitle ?? 'Local Photo & Video';
  return (
    <View style={styles.primaryRow}>
      <BrandMark size={size} tone={tone} appVariant={appVariant} />
      <View style={styles.primaryText}>
        <BrandWordmark fontSize={Math.round(size * 0.56)} label="Gallery" />
        <Text style={[theme.typography.caption, { color: theme.colors.textSecondary, marginTop: 1 }]}>
          {label}
        </Text>
      </View>
    </View>
  );
}

const styles = StyleSheet.create({
  wordmark: {
    fontWeight: '700',
    letterSpacing: -0.6,
  },
  primaryRow: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: 12,
  },
  primaryText: {
    justifyContent: 'center',
  },
  stacked: {
    alignItems: 'center',
    gap: 10,
  },
  stackedText: {
    alignItems: 'center',
    gap: 4,
  },
  stackedTagline: {
    fontSize: 10,
    fontWeight: '600',
    letterSpacing: 1.4,
  },
});
