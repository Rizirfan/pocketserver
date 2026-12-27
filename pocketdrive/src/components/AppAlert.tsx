import React, { useCallback, useEffect, useRef, useState } from 'react';
import { Modal, Pressable, StyleSheet, Text, View } from 'react-native';
import { useAppTheme } from '@/theme/ThemeProvider';
import { MIN_TOUCH_TARGET } from '@/theme/tokens';

export interface AppAlertButton {
  text: string;
  style?: 'default' | 'cancel' | 'destructive';
  onPress?: () => void | Promise<void>;
}

interface AppAlertPayload {
  title?: string;
  message?: string;
  buttons: AppAlertButton[];
}

let listener: ((payload: AppAlertPayload) => void) | null = null;
let pending: AppAlertPayload | null = null;

export function showAppAlert(
  title?: string,
  message?: string,
  buttons?: AppAlertButton[]
) {
  const payload: AppAlertPayload = {
    title,
    message,
    buttons: buttons && buttons.length > 0 ? buttons : [{ text: 'OK' }],
  };
  if (listener) listener(payload);
  else pending = payload;
}

export function AppAlertHost() {
  const { theme } = useAppTheme();
  const [current, setCurrent] = useState<AppAlertPayload | null>(null);
  const queueRef = useRef<AppAlertPayload[]>([]);

  useEffect(() => {
    listener = (payload) => {
      queueRef.current.push(payload);
      setCurrent((prev) => prev ?? queueRef.current.shift() ?? payload);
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
    (btn: AppAlertButton) => {
      setCurrent(null);
      try {
        const res = btn.onPress?.();
        if (res && typeof res.catch === 'function') res.catch(() => {});
      } catch {
        // Ignore handler error.
      }
      advance();
    },
    [advance]
  );

  if (!current) return null;

  return (
    <Modal visible transparent animationType="fade" onRequestClose={advance}>
      <View style={[styles.backdrop, { backgroundColor: theme.colors.scrim }]}>
        <View
          style={[
            styles.card,
            { backgroundColor: theme.colors.surfaceElevated, borderColor: theme.colors.border },
          ]}
        >
          {current.title ? (
            <Text style={[styles.title, { color: theme.colors.textPrimary }]}>{current.title}</Text>
          ) : null}
          {current.message ? (
            <Text style={[styles.message, { color: theme.colors.textSecondary }]}>
              {current.message}
            </Text>
          ) : null}
          <View style={styles.actions}>
            {current.buttons.map((btn, i) => {
              const isDestructive = btn.style === 'destructive';
              const isCancel = btn.style === 'cancel';
              const bg = isDestructive
                ? theme.colors.danger
                : isCancel
                  ? theme.colors.surfaceSubtle
                  : theme.colors.accent;
              const fg = isCancel ? theme.colors.textPrimary : '#FFFFFF';
              return (
                <Pressable
                  key={`${btn.text}-${i}`}
                  onPress={() => handlePress(btn)}
                  style={[styles.btn, { backgroundColor: bg }]}
                >
                  <Text style={[styles.btnText, { color: fg }]}>{btn.text}</Text>
                </Pressable>
              );
            })}
          </View>
        </View>
      </View>
    </Modal>
  );
}

const styles = StyleSheet.create({
  backdrop: {
    flex: 1,
    justifyContent: 'center',
    alignItems: 'center',
    padding: 24,
  },
  card: {
    width: '100%',
    maxWidth: 340,
    borderRadius: 20,
    borderWidth: 1,
    padding: 20,
    gap: 10,
  },
  title: {
    fontSize: 17,
    fontWeight: '700',
  },
  message: {
    fontSize: 14,
    lineHeight: 20,
  },
  actions: {
    flexDirection: 'row',
    justifyContent: 'flex-end',
    flexWrap: 'wrap',
    gap: 8,
    marginTop: 8,
  },
  btn: {
    minHeight: MIN_TOUCH_TARGET - 6,
    paddingHorizontal: 16,
    borderRadius: 999,
    justifyContent: 'center',
    alignItems: 'center',
  },
  btnText: {
    fontSize: 14,
    fontWeight: '600',
  },
});
