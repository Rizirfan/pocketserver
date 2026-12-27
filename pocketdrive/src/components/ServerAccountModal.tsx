import React, { useState } from 'react';
import {
  Modal,
  Pressable,
  ScrollView,
  StyleSheet,
  Text,
  TextInput,
  View,
} from 'react-native';
import { useSafeAreaInsets } from 'react-native-safe-area-context';
import { CloseIcon, TrashIcon } from '@/components/Icons';
import { setClipboardText } from '@/native/pocketDriveNative';
import { useDrive } from '@/store/driveStore';
import { useAppTheme, type ThemePreference } from '@/theme/ThemeProvider';
import { formatBytes } from '@/utils/format';

export function ServerAccountModal({
  visible,
  onClose,
  onOpenConnect,
}: {
  visible: boolean;
  onClose: () => void;
  onOpenConnect: () => void;
}) {
  const { theme, preference, setPreference } = useAppTheme();
  const insets = useSafeAreaInsets();
  const {
    server,
    serverOnline,
    user,
    sessions,
    quickMsgs,
    sendQuickMsg,
    removeQuickMsg,
    revokeUserSession,
    signOut,
  } = useDrive();

  const [msgDraft, setMsgDraft] = useState('');

  const quotaPct =
    user && user.quotaBytes > 0
      ? Math.min(1, Math.max(0, user.usedBytes / user.quotaBytes))
      : 0;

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
              Server & Account
            </Text>
            <Pressable onPress={onClose} hitSlop={10}>
              <CloseIcon color={theme.colors.textSecondary} size={22} />
            </Pressable>
          </View>

          <ScrollView contentContainerStyle={styles.scroll} showsVerticalScrollIndicator={false}>
            {/* Server Card */}
            <View
              style={[
                styles.card,
                { backgroundColor: theme.colors.surface, borderColor: theme.colors.border },
              ]}
            >
              <View style={styles.rowBetween}>
                <View style={styles.statusRow}>
                  <View
                    style={[
                      styles.dot,
                      { backgroundColor: serverOnline ? theme.colors.success : theme.colors.danger },
                    ]}
                  />
                  <Text style={[styles.cardTitle, { color: theme.colors.textPrimary }]}>
                    {server?.serverName ?? 'Not Connected'}
                  </Text>
                </View>
                <Pressable
                  onPress={() => {
                    onClose();
                    onOpenConnect();
                  }}
                >
                  <Text style={{ color: theme.colors.accent, fontWeight: '600', fontSize: 13 }}>
                    Switch
                  </Text>
                </Pressable>
              </View>
              <Text style={[styles.subText, { color: theme.colors.textSecondary }]}>
                {server?.endpoint ?? 'Tap Switch to pair a Pock Agent server'}
              </Text>
              {user ? (
                <>
                  <Text style={[styles.subText, { color: theme.colors.textSecondary }]}>
                    Signed in as @{user.username} ({user.role})
                  </Text>
                  <View style={[styles.barTrack, { backgroundColor: theme.colors.surfaceSubtle }]}>
                    <View
                      style={[
                        styles.barFill,
                        { width: `${quotaPct * 100}%`, backgroundColor: theme.colors.accent },
                      ]}
                    />
                  </View>
                  <Text style={[styles.caption, { color: theme.colors.textTertiary }]}>
                    {formatBytes(user.usedBytes)} used of{' '}
                    {user.quotaBytes > 0 ? formatBytes(user.quotaBytes) : 'unlimited'}
                  </Text>
                </>
              ) : null}
            </View>

            {/* Quick Msg / Shared Clipboard */}
            {server ? (
              <View
                style={[
                  styles.card,
                  { backgroundColor: theme.colors.surface, borderColor: theme.colors.border },
                ]}
              >
                <Text style={[styles.cardTitle, { color: theme.colors.textPrimary }]}>
                  Quick Msg (LAN Clipboard)
                </Text>
                <View style={styles.msgInputRow}>
                  <TextInput
                    value={msgDraft}
                    onChangeText={setMsgDraft}
                    placeholder="Send text or link to other devices…"
                    placeholderTextColor={theme.colors.textTertiary}
                    style={[
                      styles.msgInput,
                      {
                        color: theme.colors.textPrimary,
                        backgroundColor: theme.colors.background,
                        borderColor: theme.colors.border,
                      },
                    ]}
                  />
                  <Pressable
                    onPress={() => {
                      const t = msgDraft.trim();
                      if (!t) return;
                      setMsgDraft('');
                      sendQuickMsg(t).catch(() => {});
                    }}
                    style={[styles.sendBtn, { backgroundColor: theme.colors.accent }]}
                  >
                    <Text style={{ color: '#FFFFFF', fontWeight: '700', fontSize: 13 }}>Send</Text>
                  </Pressable>
                </View>
                {quickMsgs.slice(0, 6).map((m) => (
                  <View
                    key={m.i}
                    style={[styles.msgRow, { borderTopColor: theme.colors.separator }]}
                  >
                    <Pressable
                      style={{ flex: 1 }}
                      onPress={() => setClipboardText(m.t).catch(() => {})}
                    >
                      <Text style={{ color: theme.colors.textPrimary, fontSize: 13 }}>
                        {m.t}
                      </Text>
                      <Text style={{ color: theme.colors.textTertiary, fontSize: 11, marginTop: 2 }}>
                        Tap to copy
                      </Text>
                    </Pressable>
                    <Pressable onPress={() => removeQuickMsg(m.i).catch(() => {})} hitSlop={8}>
                      <TrashIcon color={theme.colors.textTertiary} size={16} />
                    </Pressable>
                  </View>
                ))}
              </View>
            ) : null}

            {/* Appearance */}
            <View
              style={[
                styles.card,
                { backgroundColor: theme.colors.surface, borderColor: theme.colors.border },
              ]}
            >
              <Text style={[styles.cardTitle, { color: theme.colors.textPrimary }]}>
                Appearance
              </Text>
              <View style={styles.themeRow}>
                {(['system', 'light', 'dark'] as ThemePreference[]).map((pref) => {
                  const active = preference === pref;
                  return (
                    <Pressable
                      key={pref}
                      onPress={() => setPreference(pref)}
                      style={[
                        styles.themePill,
                        {
                          backgroundColor: active
                            ? theme.colors.accent
                            : theme.colors.surfaceSubtle,
                        },
                      ]}
                    >
                      <Text
                        style={{
                          color: active ? '#FFFFFF' : theme.colors.textPrimary,
                          fontWeight: '600',
                          fontSize: 13,
                        }}
                      >
                        {pref.charAt(0).toUpperCase() + pref.slice(1)}
                      </Text>
                    </Pressable>
                  );
                })}
              </View>
            </View>

            {/* Sessions */}
            {sessions.length > 0 ? (
              <View
                style={[
                  styles.card,
                  { backgroundColor: theme.colors.surface, borderColor: theme.colors.border },
                ]}
              >
                <Text style={[styles.cardTitle, { color: theme.colors.textPrimary }]}>
                  Active Sessions ({sessions.length})
                </Text>
                {sessions.slice(0, 6).map((s) => (
                  <View
                    key={s.id}
                    style={[styles.msgRow, { borderTopColor: theme.colors.separator }]}
                  >
                    <View style={{ flex: 1 }}>
                      <Text style={{ color: theme.colors.textPrimary, fontSize: 13, fontWeight: '500' }}>
                        {s.ipAddress ?? 'Device Session'}
                      </Text>
                      <Text style={{ color: theme.colors.textTertiary, fontSize: 11 }}>
                        {s.createdAt.slice(0, 10)} {s.revokedAt ? '· Revoked' : ''}
                      </Text>
                    </View>
                    {!s.revokedAt ? (
                      <Pressable onPress={() => revokeUserSession(s.id).catch(() => {})}>
                        <Text style={{ color: theme.colors.danger, fontSize: 12, fontWeight: '600' }}>
                          Revoke
                        </Text>
                      </Pressable>
                    ) : null}
                  </View>
                ))}
              </View>
            ) : null}

            {server ? (
              <Pressable
                onPress={() => {
                  signOut()
                    .then(() => onClose())
                    .catch(() => {});
                }}
                style={[
                  styles.signOutBtn,
                  { backgroundColor: theme.colors.surface, borderColor: theme.colors.border },
                ]}
              >
                <Text style={{ color: theme.colors.danger, fontWeight: '700', fontSize: 15 }}>
                  Disconnect & Sign Out
                </Text>
              </Pressable>
            ) : null}

            <Text style={[styles.brandFooter, { color: theme.colors.textTertiary }]}>
              Pock Drive
            </Text>
          </ScrollView>
        </View>
      </View>
    </Modal>
  );
}

const styles = StyleSheet.create({
  backdrop: { flex: 1, justifyContent: 'flex-end' },
  sheet: {
    maxHeight: '88%',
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
  title: { fontSize: 20, fontWeight: '700' },
  scroll: { gap: 12, paddingBottom: 24 },
  card: {
    borderRadius: 18,
    borderWidth: 1,
    padding: 14,
    gap: 8,
  },
  rowBetween: { flexDirection: 'row', justifyContent: 'space-between', alignItems: 'center' },
  statusRow: { flexDirection: 'row', alignItems: 'center', gap: 8 },
  dot: { width: 8, height: 8, borderRadius: 4 },
  cardTitle: { fontSize: 15, fontWeight: '700' },
  subText: { fontSize: 13 },
  caption: { fontSize: 12 },
  barTrack: { height: 7, borderRadius: 4, overflow: 'hidden', marginTop: 4 },
  barFill: { height: '100%', borderRadius: 4 },
  msgInputRow: { flexDirection: 'row', gap: 8, alignItems: 'center' },
  msgInput: {
    flex: 1,
    height: 40,
    borderRadius: 10,
    borderWidth: 1,
    paddingHorizontal: 12,
    fontSize: 13,
  },
  sendBtn: {
    height: 40,
    paddingHorizontal: 14,
    borderRadius: 10,
    justifyContent: 'center',
    alignItems: 'center',
  },
  msgRow: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: 10,
    paddingTop: 8,
    borderTopWidth: 1,
  },
  themeRow: { flexDirection: 'row', gap: 8 },
  themePill: {
    flex: 1,
    height: 38,
    borderRadius: 10,
    justifyContent: 'center',
    alignItems: 'center',
  },
  signOutBtn: {
    height: 50,
    borderRadius: 16,
    borderWidth: 1,
    justifyContent: 'center',
    alignItems: 'center',
  },
  brandFooter: {
    textAlign: 'center',
    fontSize: 13,
    fontWeight: '700',
    letterSpacing: 1.2,
    textTransform: 'uppercase',
    opacity: 0.45,
    paddingTop: 10,
    paddingBottom: 6,
  },
});
