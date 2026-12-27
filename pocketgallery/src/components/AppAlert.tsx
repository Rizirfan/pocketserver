import React, { useCallback, useEffect, useRef, useState } from 'react';
import { Image, Modal, Pressable, StyleSheet, Text, View } from 'react-native';
import { CloseIcon, VideoIcon } from '@/components/Icons';
import { useAppTheme } from '@/theme/ThemeProvider';
import { MIN_TOUCH_TARGET } from '@/theme/tokens';

export interface AppAlertButton {
  text: string;
  style?: 'default' | 'cancel' | 'destructive';
  onPress?: () => void | Promise<void>;
}

export interface AppAlertThumb {
  uri: string;
  mediaType?: 'photo' | 'video';
}

export interface AppAlertOptions {
  thumbnails?: AppAlertThumb[];
  totalCount?: number;
}

interface AppAlertPayload {
  title?: string;
  message?: string;
  buttons: AppAlertButton[];
  thumbnails?: AppAlertThumb[];
  totalCount?: number;
}

let listener: ((payload: AppAlertPayload) => void) | null = null;
let pending: AppAlertPayload | null = null;

/**
 * Custom product alert card replacing React Native's native Alert.alert
 * across Pock Gallery — single crisp card with close button and optional
 * mini media preview tiles for delete/trash actions.
 */
export function showAppAlert(
  title?: string,
  message?: string,
  buttons?: AppAlertButton[],
  options?: AppAlertOptions
) {
  const payload: AppAlertPayload = {
    title,
    message,
    buttons: buttons && buttons.length > 0 ? buttons : [{ text: 'OK' }],
    thumbnails: options?.thumbnails,
    totalCount: options?.totalCount,
  };
  if (listener) {
    listener(payload);
  } else {
    pending = payload;
  }
}

function runButtonPress(button?: AppAlertButton) {
  if (!button?.onPress) return;
  try {
    const result = button.onPress();
    if (result && typeof result.catch === 'function') {
      result.catch(() => {});
    }
  } catch {
    // Keep dialog resilient.
  }
}

export function AppAlertHost() {
  const { theme } = useAppTheme();
  const [current, setCurrent] = useState<AppAlertPayload | null>(null);
  const queueRef = useRef<AppAlertPayload[]>([]);

  useEffect(() => {
    listener = (payload) => {
      queueRef.current.push(payload);
      setCurrent((prev) => {
        if (prev) return prev;
        return queueRef.current.shift() ?? payload;
      });
    };
    if (pending) {
      const first = pending;
      pending = null;
      queueRef.current.unshift(first);
      setCurrent(queueRef.current.shift() ?? null);
    }
    return () => {
      listener = null;
    };
  }, []);

  const advance = useCallback(() => {
    setCurrent(queueRef.current.shift() ?? null);
  }, []);

  const handlePress = useCallback(
    (button: AppAlertButton) => {
      setCurrent(null);
      runButtonPress(button);
      advance();
    },
    [advance]
  );

  const handleDismiss = useCallback(() => {
    const cancelButton = current?.buttons.find((b) => b.style === 'cancel');
    setCurrent(null);
    runButtonPress(cancelButton);
    advance();
  }, [advance, current]);

  if (!current) return null;

  const isRow = current.buttons.length === 2;
  const thumbs = current.thumbnails?.slice(0, 4) ?? [];
  const totalCount = current.totalCount ?? current.thumbnails?.length ?? 0;
  const extraCount = totalCount > 4 ? totalCount - 4 : 0;

  return (
    <Modal
      visible
      transparent
      animationType="fade"
      statusBarTranslucent
      onRequestClose={handleDismiss}
    >
      <Pressable
        accessibilityRole="button"
        accessibilityLabel="Dismiss"
        onPress={handleDismiss}
        style={[styles.backdrop, { backgroundColor: theme.colors.scrim }]}
      >
        <Pressable
          accessibilityRole="none"
          onPress={() => {}}
          style={[
            styles.card,
            {
              backgroundColor: theme.colors.surface,
              borderColor: theme.colors.border,
            },
          ]}
        >
          <View style={styles.headerRow}>
            <Text
              style={[
                theme.typography.sectionTitle,
                styles.crispText,
                styles.title,
                { color: theme.colors.textPrimary },
              ]}
            >
              {current.title ?? ''}
            </Text>
            <Pressable
              accessibilityRole="button"
              accessibilityLabel="Close dialog"
              onPress={handleDismiss}
              hitSlop={10}
              style={styles.closeBtn}
            >
              <CloseIcon color={theme.colors.textSecondary} size={18} />
            </Pressable>
          </View>

          {thumbs.length > 0 ? (
            <View style={styles.thumbStrip}>
              {thumbs.map((t, idx) => {
                const isOverflowTile = idx === 3 && extraCount > 0;
                return (
                  <View
                    key={`${t.uri}-${idx}`}
                    style={[
                      styles.miniThumb,
                      { backgroundColor: theme.colors.surfaceSubtle },
                    ]}
                  >
                    <Image
                      source={{ uri: t.uri }}
                      style={styles.miniThumbImg}
                      resizeMode="cover"
                      fadeDuration={0}
                    />
                    {t.mediaType === 'video' && !isOverflowTile ? (
                      <View style={styles.videoTag}>
                        <VideoIcon color="#FFFFFF" size={11} />
                      </View>
                    ) : null}
                    {isOverflowTile ? (
                      <View style={styles.overflowOverlay}>
                        <Text style={styles.overflowText}>+{extraCount}</Text>
                      </View>
                    ) : null}
                  </View>
                );
              })}
            </View>
          ) : null}

          {current.message ? (
            <Text
              style={[
                theme.typography.callout,
                styles.crispText,
                styles.message,
                { color: theme.colors.textSecondary },
              ]}
            >
              {current.message}
            </Text>
          ) : null}

          <View style={[styles.buttons, isRow ? styles.buttonsRow : styles.buttonsColumn]}>
            {current.buttons.map((button) => {
              const isCancel = button.style === 'cancel';
              const isDestructive = button.style === 'destructive';
              return (
                <Pressable
                  key={button.text}
                  accessibilityRole="button"
                  accessibilityLabel={button.text}
                  onPress={() => handlePress(button)}
                  style={({ pressed }) => [
                    styles.button,
                    isRow && styles.buttonFlex,
                    {
                      backgroundColor: isDestructive
                        ? theme.colors.danger
                        : isCancel
                          ? theme.colors.surfaceSubtle
                          : theme.colors.accent,
                      opacity: pressed ? 0.85 : 1,
                      transform: [{ scale: pressed ? 0.97 : 1 }],
                    },
                  ]}
                >
                  <Text
                    style={[
                      theme.typography.calloutMedium,
                      styles.crispText,
                      {
                        color: isCancel ? theme.colors.textPrimary : '#FFFFFF',
                      },
                    ]}
                  >
                    {button.text}
                  </Text>
                </Pressable>
              );
            })}
          </View>
        </Pressable>
      </Pressable>
    </Modal>
  );
}

const styles = StyleSheet.create({
  backdrop: {
    flex: 1,
    alignItems: 'center',
    justifyContent: 'center',
    padding: 24,
  },
  card: {
    width: '100%',
    maxWidth: 340,
    borderRadius: 20,
    borderWidth: 1,
    padding: 18,
    shadowColor: '#000000',
    shadowOpacity: 0.22,
    shadowRadius: 16,
    shadowOffset: { width: 0, height: 6 },
    elevation: 12,
  },
  headerRow: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: 8,
  },
  closeBtn: {
    width: 30,
    height: 30,
    borderRadius: 15,
    alignItems: 'center',
    justifyContent: 'center',
  },
  crispText: {
    includeFontPadding: false,
  },
  title: {
    flex: 1,
  },
  thumbStrip: {
    flexDirection: 'row',
    justifyContent: 'center',
    alignItems: 'center',
    gap: 8,
    marginTop: 14,
  },
  miniThumb: {
    width: 60,
    height: 60,
    borderRadius: 12,
    overflow: 'hidden',
    position: 'relative',
  },
  miniThumbImg: {
    width: '100%',
    height: '100%',
  },
  videoTag: {
    position: 'absolute',
    bottom: 4,
    right: 4,
    width: 18,
    height: 18,
    borderRadius: 9,
    backgroundColor: 'rgba(0,0,0,0.62)',
    alignItems: 'center',
    justifyContent: 'center',
  },
  overflowOverlay: {
    position: 'absolute',
    top: 0,
    left: 0,
    right: 0,
    bottom: 0,
    backgroundColor: 'rgba(0,0,0,0.58)',
    alignItems: 'center',
    justifyContent: 'center',
  },
  overflowText: {
    color: '#FFFFFF',
    fontSize: 14,
    fontWeight: '700',
  },
  message: {
    marginTop: 10,
    lineHeight: 20,
  },
  buttons: {
    marginTop: 18,
    gap: 10,
  },
  buttonsRow: {
    flexDirection: 'row',
  },
  buttonsColumn: {
    flexDirection: 'column',
  },
  button: {
    minHeight: MIN_TOUCH_TARGET,
    borderRadius: 999,
    paddingHorizontal: 16,
    alignItems: 'center',
    justifyContent: 'center',
  },
  buttonFlex: {
    flex: 1,
  },
});
