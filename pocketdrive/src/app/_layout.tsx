import React from 'react';
import { View } from 'react-native';
import { StatusBar } from 'expo-status-bar';
import { Stack } from 'expo-router';
import { SafeAreaProvider } from 'react-native-safe-area-context';
import { AppAlertHost } from '@/components/AppAlert';
import { AudioMiniPlayer } from '@/components/AudioMiniPlayer';
import { DriveProvider } from '@/store/driveStore';
import { ThemeProvider, useAppTheme } from '@/theme/ThemeProvider';

function RootNavigator() {
  const { theme } = useAppTheme();

  return (
    <View style={{ flex: 1, backgroundColor: theme.colors.background }}>
      <StatusBar style={theme.mode === 'dark' ? 'light' : 'dark'} />
      <Stack
        screenOptions={{
          headerShown: false,
          contentStyle: { backgroundColor: theme.colors.background },
          animation: 'slide_from_right',
        }}
      >
        <Stack.Screen name="index" />
        <Stack.Screen
          name="viewer"
          options={{
            animation: 'slide_from_bottom',
          }}
        />
        <Stack.Screen
          name="player"
          options={{
            animation: 'fade',
            contentStyle: { backgroundColor: '#000000' },
          }}
        />
      </Stack>
      <AudioMiniPlayer />
      <AppAlertHost />
    </View>
  );
}

export default function RootLayout() {
  return (
    <SafeAreaProvider>
      <ThemeProvider>
        <DriveProvider>
          <RootNavigator />
        </DriveProvider>
      </ThemeProvider>
    </SafeAreaProvider>
  );
}
