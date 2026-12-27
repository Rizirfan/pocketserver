import type { TextStyle } from 'react-native';

export interface ThemeColors {
  background: string;
  surface: string;
  surfaceElevated: string;
  surfaceSubtle: string;
  textPrimary: string;
  textSecondary: string;
  textTertiary: string;
  accent: string;
  accentPressed: string;
  accentSubtle: string;
  border: string;
  separator: string;
  danger: string;
  success: string;
  warning: string;
  scrim: string;
}

export interface AppTheme {
  mode: 'light' | 'dark';
  colors: ThemeColors;
  spacing: typeof spacing;
  radii: typeof radii;
  typography: typeof typography;
}

export const MIN_TOUCH_TARGET = 48;

export const PockBrand = {
  name: 'POCK',
  displayName: 'Pock Drive',
  colors: {
    bluePrimary: '#2563EB',
    blueDeep: '#0A1A44',
    white: '#FFFFFF',
    black: '#000000',
    surfaceDark: '#09090B',
    surfaceLight: '#F8FAFC',
  },
} as const;

export const spacing = {
  xxs: 2,
  xs: 4,
  sm: 8,
  md: 12,
  lg: 16,
  xl: 20,
  xxl: 24,
  xxxl: 32,
} as const;

export const radii = {
  xs: 6,
  sm: 10,
  md: 14,
  lg: 18,
  pill: 999,
} as const;

export const typography: Record<string, TextStyle> = {
  largeTitle: {
    fontSize: 32,
    lineHeight: 38,
    fontWeight: '700',
    letterSpacing: -0.6,
  },
  title: {
    fontSize: 22,
    lineHeight: 28,
    fontWeight: '700',
    letterSpacing: -0.3,
  },
  sectionTitle: {
    fontSize: 17,
    lineHeight: 22,
    fontWeight: '600',
    letterSpacing: -0.2,
  },
  body: {
    fontSize: 15,
    lineHeight: 21,
    fontWeight: '400',
  },
  bodyMedium: {
    fontSize: 15,
    lineHeight: 21,
    fontWeight: '500',
  },
  callout: {
    fontSize: 13,
    lineHeight: 18,
    fontWeight: '400',
  },
  calloutMedium: {
    fontSize: 13,
    lineHeight: 18,
    fontWeight: '600',
  },
  caption: {
    fontSize: 12,
    lineHeight: 16,
    fontWeight: '500',
  },
};

export const lightTheme: AppTheme = {
  mode: 'light',
  colors: {
    background: '#F2F4F8',
    surface: '#FFFFFF',
    surfaceElevated: '#FFFFFF',
    surfaceSubtle: '#E6EAF2',
    textPrimary: '#0F172A',
    textSecondary: '#64748B',
    textTertiary: '#94A3B8',
    accent: '#2563EB',
    accentPressed: '#1D4ED8',
    accentSubtle: 'rgba(37, 99, 235, 0.11)',
    border: 'rgba(15, 23, 42, 0.08)',
    separator: 'rgba(15, 23, 42, 0.07)',
    danger: '#DC2626',
    success: '#16A34A',
    warning: '#D97706',
    scrim: 'rgba(15, 23, 42, 0.42)',
  },
  spacing,
  radii,
  typography,
};

export const darkTheme: AppTheme = {
  mode: 'dark',
  colors: {
    background: '#09090B',
    surface: '#14161A',
    surfaceElevated: '#1C1F26',
    surfaceSubtle: '#1E222B',
    textPrimary: '#F8FAFC',
    textSecondary: '#94A3B8',
    textTertiary: '#64748B',
    accent: '#3B82F6',
    accentPressed: '#60A5FA',
    accentSubtle: 'rgba(59, 130, 246, 0.16)',
    border: 'rgba(255, 255, 255, 0.09)',
    separator: 'rgba(255, 255, 255, 0.07)',
    danger: '#EF4444',
    success: '#22C55E',
    warning: '#F59E0B',
    scrim: 'rgba(0, 0, 0, 0.62)',
  },
  spacing,
  radii,
  typography,
};
