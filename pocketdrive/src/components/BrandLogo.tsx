import React from 'react';
import { StyleSheet, Text, View } from 'react-native';
import Svg, { Circle, Defs, G, LinearGradient, Path, Rect, Stop } from 'react-native-svg';
import { useAppTheme } from '@/theme/ThemeProvider';

export function BrandLogo({
  size = 32,
  showWordmark = false,
}: {
  size?: number;
  showWordmark?: boolean;
}) {
  const { theme } = useAppTheme();
  return (
    <View style={styles.row}>
      <Svg width={size} height={size} viewBox="0 0 100 100">
        <Defs>
          <LinearGradient id="pdGrad" x1="0" y1="0" x2="1" y2="1">
            <Stop offset="0%" stopColor="#2563EB" />
            <Stop offset="100%" stopColor="#0A1A44" />
          </LinearGradient>
        </Defs>
        <Rect width="100" height="100" rx="22" fill="url(#pdGrad)" />
        <G transform="translate(14 14) scale(0.72)">
          <Circle cx="50" cy="50" r="32" fill="none" stroke="#FFFFFF" strokeWidth="14" />
          {/* Inbox tray: cavity + status dot knocked out (even-odd) */}
          <Path
            fillRule="evenodd"
            fill="#FFFFFF"
            d="M38 44H62Q64.5 44 65 46.5L66.8 53Q67 62 61 62.5H39Q33 62 33.2 53L35 46.5Q35.5 44 38 44Z M38.8 46.3H61.2Q62.8 46.3 63.2 48L64 52.5H57.5Q56 55.8 50 55.8Q44 55.8 42.5 52.5H36L36.8 48Q37.2 46.3 38.8 46.3Z M62.1 58.8a1.6 1.6 0 1 1-3.2 0a1.6 1.6 0 1 1 3.2 0Z"
          />
        </G>
      </Svg>
      {showWordmark ? (
        <View style={styles.wordmark}>
          <Text style={[styles.title, { color: theme.colors.textPrimary }]}>Pock Drive</Text>
        </View>
      ) : null}
    </View>
  );
}

const styles = StyleSheet.create({
  row: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: 10,
  },
  wordmark: {
    justifyContent: 'center',
  },
  title: {
    fontSize: 18,
    fontWeight: '700',
    letterSpacing: -0.3,
  },
});
