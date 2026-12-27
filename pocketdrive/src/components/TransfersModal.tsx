import React from 'react';
import { Modal, Pressable, ScrollView, StyleSheet, Text, View } from 'react-native';
import { useSafeAreaInsets } from 'react-native-safe-area-context';
import { CloseIcon, TransferIcon } from '@/components/Icons';
import { useDrive } from '@/store/driveStore';
import { useAppTheme } from '@/theme/ThemeProvider';
import { formatBytes } from '@/utils/format';

export function TransfersModal({
  visible,
  onClose,
}: {
  visible: boolean;
  onClose: () => void;
}) {
  const { theme } = useAppTheme();
  const insets = useSafeAreaInsets();
  const { transfers, clearTransfers } = useDrive();

  return (
    <Modal visible={visible} animationType="slide" transparent onRequestClose={onClose}>
      <View style={[styles.backdrop, { backgroundColor: theme.colors.scrim }]}>
        <View
          style={[
            styles.sheet,
            {
              backgroundColor: theme.colors.background,
              paddingBottom: Math.max(insets.bottom, 20),
            },
          ]}
        >
          <View style={styles.topRow}>
            <Text style={[styles.title, { color: theme.colors.textPrimary }]}>
              Transfers ({transfers.length})
            </Text>
            <View style={styles.topRight}>
              {transfers.length > 0 ? (
                <Pressable onPress={() => clearTransfers().catch(() => {})}>
                  <Text style={{ color: theme.colors.accent, fontWeight: '600', fontSize: 13 }}>
                    Clear done
                  </Text>
                </Pressable>
              ) : null}
              <Pressable onPress={onClose} hitSlop={10}>
                <CloseIcon color={theme.colors.textSecondary} size={22} />
              </Pressable>
            </View>
          </View>

          <ScrollView contentContainerStyle={styles.list}>
            {transfers.length === 0 ? (
              <View style={styles.empty}>
                <TransferIcon color={theme.colors.textTertiary} size={36} />
                <Text style={{ color: theme.colors.textSecondary, fontSize: 14, marginTop: 8 }}>
                  No recent uploads or downloads
                </Text>
              </View>
            ) : (
              transfers.map((tr) => {
                const pct =
                  tr.totalBytes > 0
                    ? Math.min(1, Math.max(0, tr.transferredBytes / tr.totalBytes))
                    : tr.status === 'completed'
                      ? 1
                      : 0;
                const statusColor =
                  tr.status === 'completed'
                    ? theme.colors.success
                    : tr.status === 'failed'
                      ? theme.colors.danger
                      : theme.colors.accent;
                return (
                  <View
                    key={tr.id}
                    style={[
                      styles.itemCard,
                      { backgroundColor: theme.colors.surface, borderColor: theme.colors.border },
                    ]}
                  >
                    <View style={styles.rowBetween}>
                      <Text
                        style={[styles.filename, { color: theme.colors.textPrimary }]}
                        numberOfLines={1}
                      >
                        {tr.filename}
                      </Text>
                      <Text style={{ color: statusColor, fontSize: 12, fontWeight: '600' }}>
                        {tr.status}
                      </Text>
                    </View>
                    <Text style={{ color: theme.colors.textSecondary, fontSize: 12 }}>
                      {tr.direction.toUpperCase()} · {formatBytes(tr.transferredBytes)} /{' '}
                      {formatBytes(tr.totalBytes)}
                    </Text>
                    <View style={[styles.barTrack, { backgroundColor: theme.colors.surfaceSubtle }]}>
                      <View
                        style={[
                          styles.barFill,
                          { width: `${pct * 100}%`, backgroundColor: statusColor },
                        ]}
                      />
                    </View>
                    {tr.error ? (
                      <Text style={{ color: theme.colors.danger, fontSize: 11 }}>{tr.error}</Text>
                    ) : null}
                  </View>
                );
              })
            )}
          </ScrollView>
        </View>
      </View>
    </Modal>
  );
}

const styles = StyleSheet.create({
  backdrop: { flex: 1, justifyContent: 'flex-end' },
  sheet: {
    maxHeight: '80%',
    borderTopLeftRadius: 26,
    borderTopRightRadius: 26,
    paddingHorizontal: 18,
    paddingTop: 18,
  },
  topRow: {
    flexDirection: 'row',
    justifyContent: 'space-between',
    alignItems: 'center',
    marginBottom: 14,
  },
  topRight: { flexDirection: 'row', alignItems: 'center', gap: 14 },
  title: { fontSize: 20, fontWeight: '700' },
  list: { gap: 10, paddingBottom: 24 },
  empty: { paddingVertical: 48, alignItems: 'center' },
  itemCard: {
    borderRadius: 16,
    borderWidth: 1,
    padding: 12,
    gap: 6,
  },
  rowBetween: { flexDirection: 'row', justifyContent: 'space-between', alignItems: 'center', gap: 8 },
  filename: { flex: 1, fontSize: 14, fontWeight: '600' },
  barTrack: { height: 5, borderRadius: 3, overflow: 'hidden' },
  barFill: { height: '100%', borderRadius: 3 },
});
