import React, { useId } from 'react';
import { Image, StyleSheet, Text, View } from 'react-native';
import Svg, { Defs, G, LinearGradient, Path, Rect, Stop } from 'react-native-svg';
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
const GALLERY_LOGO_SOURCE = require('../../assets/favicon.png');

function MonochromeOrAltGlyph({ variant, color }: { variant: PockAppVariant; color: string }) {
  if (variant === 'agent') {
    return (
      <G fill={color}>
        <Path d="M30.5 23.0H69.5Q72.2 23.0 73.6 25.4L78.0 34.2H22.0L26.4 25.4Q27.8 23.0 30.5 23.0Z" />
        <Rect x={22} y={36.2} width={56} height={12.2} rx={4} />
        <Rect x={22} y={50.6} width={56} height={12.2} rx={4} />
        <Rect x={22} y={65.0} width={56} height={12.2} rx={4} />
      </G>
    );
  }
  return (
    <G fill={color}>
      <Path d="M51.8 22.2 A28 28 0 0 1 75.5 38.5 L53.2 38.5 Z" />
      <Path d="M76.5 41.2 A28 28 0 0 1 72.2 68.5 L61.0 49.2 L74.2 41.2 Z" />
      <Path d="M70.0 70.6 A28 28 0 0 1 46.8 77.8 L58.8 57.2 Z" />
      <Path d="M44.2 77.3 A28 28 0 0 1 24.5 61.5 L46.8 61.5 Z" />
      <Path d="M23.5 58.8 A28 28 0 0 1 27.8 31.5 L39.0 50.8 L25.8 58.8 Z" />
      <Path d="M30.0 29.4 A28 28 0 0 1 49.2 22.2 L41.2 42.8 Z" />
    </G>
  );
}

/**
 * POCK brand mark: uses the official frosted-squircle Gallery shutter logo,
 * with vector fallback for monochrome or alternate suite variants.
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

  if (!isMono && appVariant === 'gallery') {
    return (
      <Image
        source={GALLERY_LOGO_SOURCE}
        style={{
          width: size,
          height: size,
          borderRadius: Math.round(size * 0.225),
        }}
        resizeMode="contain"
        accessibilityLabel="Pock Gallery logo"
      />
    );
  }

  const markColor = isMono ? (resolved === 'dark' ? '#FFFFFF' : '#0A1A44') : BLUE;
  return (
    <Svg width={size} height={size} viewBox="0 0 100 100" accessibilityLabel={`POCK ${appVariant} mark`}>
      {!isMono && (
        <Defs>
          <LinearGradient id={gid} x1="0" y1="0" x2="1" y2="1">
            <Stop offset="0%" stopColor="#FFFFFF" />
            <Stop offset="100%" stopColor="#E6ECF4" />
          </LinearGradient>
        </Defs>
      )}
      {!isMono && (
        <Rect x={1} y={1} width={98} height={98} rx={22} fill={`url(#${gid})`} stroke="#D4DCE8" strokeWidth={1.5} />
      )}
      <MonochromeOrAltGlyph variant={appVariant} color={markColor} />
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
