import React, { useCallback, useEffect, useRef, useState } from 'react';
import { Modal, Pressable, StyleSheet, Text, View } from 'react-native';
import { CloseIcon } from '@/components/Icons';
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
      <Pressable
        onPress={advance}
        style={[styles.backdrop, { backgroundColor: theme.colors.scrim }]}
      >
        <Pressable
          onPress={() => {}}
          style={[
            styles.card,
            { backgroundColor: theme.colors.surfaceElevated, borderColor: theme.colors.border },
          ]}
        >
          <View style={styles.headerRow}>
            <Text style={[styles.title, { color: theme.colors.textPrimary, flex: 1 }]}>
              {current.title ?? ''}
            </Text>
            <Pressable onPress={advance} hitSlop={10} style={styles.closeBtn}>
              <CloseIcon color={theme.colors.textSecondary} size={18} />
            </Pressable>
          </View>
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
        </Pressable>
      </Pressable>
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
    padding: 18,
    gap: 10,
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
    justifyContent: 'center',
    alignItems: 'center',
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
