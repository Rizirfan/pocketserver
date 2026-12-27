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
  tabBarBackground: string;
}

export interface AppTheme {
  mode: 'light' | 'dark';
  colors: ThemeColors;
  spacing: typeof spacing;
  radii: typeof radii;
  typography: typeof typography;
}

export const MIN_TOUCH_TARGET = 48;

/** POCK master-brand tokens (see logo/pock_brand_identity_app_implementation_guide.md). */
export const PockBrand = {
  name: 'POCK',
  variant: 'gallery',
  displayName: 'Pock Gallery',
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
  gradient: ['#2563EB', '#0A1A44'],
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
  xs: 4,
  sm: 8,
  md: 12,
  lg: 16,
  pill: 999,
} as const;

export const typography: Record<string, TextStyle> = {
  largeTitle: {
    fontSize: 30,
    lineHeight: 36,
    fontWeight: '700',
    letterSpacing: -0.5,
  },
  title: {
    fontSize: 22,
    lineHeight: 28,
    fontWeight: '700',
    letterSpacing: -0.3,
  },
  sectionTitle: {
    fontSize: 18,
    lineHeight: 24,
    fontWeight: '600',
    letterSpacing: -0.2,
  },
  body: {
    fontSize: 16,
    lineHeight: 22,
    fontWeight: '400',
  },
  bodyMedium: {
    fontSize: 16,
    lineHeight: 22,
    fontWeight: '500',
  },
  callout: {
    fontSize: 14,
    lineHeight: 20,
    fontWeight: '400',
  },
  calloutMedium: {
    fontSize: 14,
    lineHeight: 20,
    fontWeight: '500',
  },
  caption: {
    fontSize: 12,
    lineHeight: 16,
    fontWeight: '500',
    letterSpacing: 0.1,
  },
  tabLabel: {
    fontSize: 11,
    lineHeight: 14,
    fontWeight: '600',
  },
};

export const lightTheme: AppTheme = {
  mode: 'light',
  colors: {
    background: '#F8FAFC',
    surface: '#FFFFFF',
    surfaceElevated: '#FFFFFF',
    surfaceSubtle: '#E2E8F0',
    textPrimary: '#171717',
    textSecondary: '#64748B',
    textTertiary: '#94A3B8',
    accent: '#2563EB',
    accentPressed: '#0A1A44',
    accentSubtle: 'rgba(37, 99, 235, 0.10)',
    border: 'rgba(23, 23, 23, 0.08)',
    separator: 'rgba(23, 23, 23, 0.07)',
    danger: '#D93025',
    success: '#1E8E3E',
    warning: '#B06000',
    scrim: 'rgba(0, 0, 0, 0.38)',
    tabBarBackground: '#FFFFFF',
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
    surfaceElevated: '#1B1E26',
    surfaceSubtle: '#101218',
    textPrimary: '#FFFFFF',
    textSecondary: '#B9C4D6',
    textTertiary: '#8E9BB3',
    accent: '#5B8CFF',
    accentPressed: '#82B4FF',
    accentSubtle: 'rgba(91, 140, 255, 0.16)',
    border: 'rgba(255, 255, 255, 0.09)',
    separator: 'rgba(255, 255, 255, 0.08)',
    danger: '#FF453A',
    success: '#32D74B',
    warning: '#FF9F0A',
    scrim: 'rgba(0, 0, 0, 0.56)',
    tabBarBackground: '#101216',
  },
  spacing,
  radii,
  typography,
};
