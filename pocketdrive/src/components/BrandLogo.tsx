import React from 'react';
import { Image, StyleSheet, Text, View } from 'react-native';
import { useAppTheme } from '@/theme/ThemeProvider';

// Generated from user's official Pock Drive squircle mark
const DRIVE_LOGO_SOURCE = require('../../assets/favicon.png');

export function BrandLogo({
  size = 32,
  showWordmark = false,
}: {
  size?: number;
  showWordmark?: boolean;
}) {
  const { theme } = useAppTheme();
  const radius = Math.round(size * 0.225);

  return (
    <View style={styles.row}>
      <Image
        source={DRIVE_LOGO_SOURCE}
        style={{
          width: size,
          height: size,
          borderRadius: radius,
        }}
        resizeMode="contain"
        accessibilityLabel="Pock Drive logo"
      />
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
