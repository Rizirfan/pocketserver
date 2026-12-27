import React, { useState } from 'react';
import {
  ActivityIndicator,
  Modal,
  Pressable,
  ScrollView,
  StyleSheet,
  Text,
  TextInput,
  View,
} from 'react-native';
import { useSafeAreaInsets } from 'react-native-safe-area-context';
import { BrandLogo } from '@/components/BrandLogo';
import { CloseIcon, QrIcon } from '@/components/Icons';
import {
  PocketDriveQrScannerView,
  requestCameraPermission,
} from '@/native/pocketDriveNative';
import { useDrive } from '@/store/driveStore';
import { useAppTheme } from '@/theme/ThemeProvider';
import { MIN_TOUCH_TARGET } from '@/theme/tokens';
import { normalizeEndpoint } from '@/utils/format';

export function ConnectModal({
  visible,
  onClose,
}: {
  visible: boolean;
  onClose: () => void;
}) {
  const { theme } = useAppTheme();
  const insets = useSafeAreaInsets();
  const {
    server,
    discovering,
    discoverLanServer,
    connectWithPassword,
    connectWithQrPayload,
    connectMoviesOnlyLan,
  } = useDrive();

  const [endpoint, setEndpoint] = useState(server?.endpoint ?? 'http://192.168.1.50:8443');
  const [username, setUsername] = useState(server?.username ?? '');
  const [password, setPassword] = useState('');
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [scanningQr, setScanningQr] = useState(false);

  const handleFindLan = async () => {
    setError(null);
    const found = await discoverLanServer();
    if (found) {
      setEndpoint(found.endpoint);
    } else {
      setError('No Pock Agent found on Wi-Fi. Make sure Agent is running or enter URL manually.');
    }
  };

  const handleOpenQr = async () => {
    setError(null);
    const granted = await requestCameraPermission();
    if (!granted) {
      setError('Camera permission is required to scan the Agent QR code.');
      return;
    }
    setScanningQr(true);
  };

  const handleSignIn = async () => {
    const clean = normalizeEndpoint(endpoint);
    if (!clean) {
      setError('Enter a valid server address (e.g. http://192.168.1.50:8443).');
      return;
    }
    if (!username.trim() || !password) {
      setError('Enter both username and password, or tap Movies Only (LAN).');
      return;
    }
    setBusy(true);
    setError(null);
    const res = await connectWithPassword(clean, username, password);
    setBusy(false);
    if (res.ok) {
      onClose();
    } else {
      setError(res.error ?? 'Sign-in failed');
    }
  };

  const handleMoviesOnly = async () => {
    const clean = normalizeEndpoint(endpoint);
    if (!clean) {
      setError('Enter a valid LAN server URL first.');
      return;
    }
    setBusy(true);
    setError(null);
    const ok = await connectMoviesOnlyLan(clean);
    setBusy(false);
    if (ok) onClose();
    else setError(`Could not reach ${clean}`);
  };

  return (
    <Modal visible={visible} animationType="slide" onRequestClose={onClose}>
      <View
        style={[
          styles.screen,
          {
            backgroundColor: theme.colors.background,
            paddingTop: insets.top + 12,
            paddingBottom: insets.bottom + 20,
          },
        ]}
      >
        <View style={styles.header}>
          <BrandLogo size={34} showWordmark />
          {server ? (
            <Pressable onPress={onClose} style={styles.closeBtn}>
              <CloseIcon color={theme.colors.textSecondary} size={22} />
            </Pressable>
          ) : null}
        </View>

        {scanningQr ? (
          <View style={styles.qrBox}>
            <PocketDriveQrScannerView
              active={scanningQr}
              style={styles.qrView}
              onQrScanned={(ev) => {
                setScanningQr(false);
                setBusy(true);
                connectWithQrPayload(ev.nativeEvent.value)
                  .then((res) => {
                    setBusy(false);
                    if (res.ok) onClose();
                    else if (res.needsPassword && res.endpoint) {
                      setEndpoint(res.endpoint);
                      setError('Server URL scanned — enter your username and password.');
                    } else {
                      setError(res.error ?? 'QR pairing failed');
                    }
                  })
                  .catch(() => setBusy(false));
              }}
            />
            <Pressable
              onPress={() => setScanningQr(false)}
              style={[styles.qrCancel, { backgroundColor: theme.colors.surface }]}
            >
              <Text style={{ color: theme.colors.textPrimary, fontWeight: '600' }}>Cancel Scan</Text>
            </Pressable>
          </View>
        ) : (
          <ScrollView contentContainerStyle={styles.body} keyboardShouldPersistTaps="handled">
            <Text style={[styles.heroTitle, { color: theme.colors.textPrimary }]}>
              Connect to your private cloud
            </Text>
            <Text style={[styles.heroSub, { color: theme.colors.textSecondary }]}>
              Scan the QR code from Pock Agent or sign in with your LAN / Tailscale address.
            </Text>

            <View style={styles.quickRow}>
              <Pressable
                onPress={handleFindLan}
                disabled={discovering}
                style={[
                  styles.quickBtn,
                  { backgroundColor: theme.colors.surface, borderColor: theme.colors.border },
                ]}
              >
                {discovering ? (
                  <ActivityIndicator size="small" color={theme.colors.accent} />
                ) : (
                  <Text style={[styles.quickText, { color: theme.colors.accent }]}>
                    Find on Wi-Fi
                  </Text>
                )}
              </Pressable>
              <Pressable
                onPress={handleOpenQr}
                style={[
                  styles.quickBtn,
                  { backgroundColor: theme.colors.surface, borderColor: theme.colors.border },
                ]}
              >
                <QrIcon color={theme.colors.accent} size={18} />
                <Text style={[styles.quickText, { color: theme.colors.accent }]}>Scan QR</Text>
              </Pressable>
            </View>

            <View
              style={[
                styles.formCard,
                { backgroundColor: theme.colors.surface, borderColor: theme.colors.border },
              ]}
            >
              <Text style={[styles.label, { color: theme.colors.textSecondary }]}>Server URL</Text>
              <TextInput
                value={endpoint}
                onChangeText={setEndpoint}
                placeholder="http://192.168.1.50:8443"
                placeholderTextColor={theme.colors.textTertiary}
                autoCapitalize="none"
                autoCorrect={false}
                style={[
                  styles.input,
                  {
                    color: theme.colors.textPrimary,
                    backgroundColor: theme.colors.background,
                    borderColor: theme.colors.border,
                  },
                ]}
              />

              <Text style={[styles.label, { color: theme.colors.textSecondary }]}>Username</Text>
              <TextInput
                value={username}
                onChangeText={setUsername}
                placeholder="owner or user"
                placeholderTextColor={theme.colors.textTertiary}
                autoCapitalize="none"
                autoCorrect={false}
                style={[
                  styles.input,
                  {
                    color: theme.colors.textPrimary,
                    backgroundColor: theme.colors.background,
                    borderColor: theme.colors.border,
                  },
                ]}
              />

              <Text style={[styles.label, { color: theme.colors.textSecondary }]}>Password</Text>
              <TextInput
                value={password}
                onChangeText={setPassword}
                placeholder="••••••••"
                placeholderTextColor={theme.colors.textTertiary}
                secureTextEntry
                style={[
                  styles.input,
                  {
                    color: theme.colors.textPrimary,
                    backgroundColor: theme.colors.background,
                    borderColor: theme.colors.border,
                  },
                ]}
              />

              {error ? (
                <Text style={[styles.errorText, { color: theme.colors.danger }]}>{error}</Text>
              ) : null}

              <Pressable
                onPress={handleSignIn}
                disabled={busy}
                style={[styles.primaryBtn, { backgroundColor: theme.colors.accent }]}
              >
                {busy ? (
                  <ActivityIndicator color="#FFFFFF" />
                ) : (
                  <Text style={styles.primaryBtnText}>Sign In to Drive</Text>
                )}
              </Pressable>

              <Pressable
                onPress={handleMoviesOnly}
                disabled={busy}
                style={[styles.secondaryBtn, { backgroundColor: theme.colors.surfaceSubtle }]}
              >
                <Text style={[styles.secondaryBtnText, { color: theme.colors.textPrimary }]}>
                  Browse Movies Only (No Login on LAN)
                </Text>
              </Pressable>
            </View>
          </ScrollView>
        )}
      </View>
    </Modal>
  );
}

const styles = StyleSheet.create({
  screen: { flex: 1, paddingHorizontal: 18 },
  header: {
    flexDirection: 'row',
    justifyContent: 'space-between',
    alignItems: 'center',
    marginBottom: 16,
  },
  closeBtn: {
    width: MIN_TOUCH_TARGET,
    height: MIN_TOUCH_TARGET,
    justifyContent: 'center',
    alignItems: 'center',
  },
  body: { paddingBottom: 32, gap: 14 },
  heroTitle: { fontSize: 26, fontWeight: '700', letterSpacing: -0.4 },
  heroSub: { fontSize: 14, lineHeight: 20 },
  quickRow: { flexDirection: 'row', gap: 10 },
  quickBtn: {
    flex: 1,
    minHeight: MIN_TOUCH_TARGET,
    borderRadius: 14,
    borderWidth: 1,
    flexDirection: 'row',
    justifyContent: 'center',
    alignItems: 'center',
    gap: 8,
  },
  quickText: { fontSize: 14, fontWeight: '600' },
  formCard: {
    borderRadius: 20,
    borderWidth: 1,
    padding: 16,
    gap: 10,
  },
  label: { fontSize: 12, fontWeight: '600', marginTop: 4 },
  input: {
    minHeight: 46,
    borderRadius: 12,
    borderWidth: 1,
    paddingHorizontal: 14,
    fontSize: 15,
  },
  errorText: { fontSize: 13, fontWeight: '500', marginTop: 4 },
  primaryBtn: {
    minHeight: 50,
    borderRadius: 14,
    justifyContent: 'center',
    alignItems: 'center',
    marginTop: 6,
  },
  primaryBtnText: { color: '#FFFFFF', fontSize: 15, fontWeight: '700' },
  secondaryBtn: {
    minHeight: 44,
    borderRadius: 12,
    justifyContent: 'center',
    alignItems: 'center',
  },
  secondaryBtnText: { fontSize: 13, fontWeight: '600' },
  qrBox: { flex: 1, borderRadius: 20, overflow: 'hidden', position: 'relative' },
  qrView: { flex: 1 },
  qrCancel: {
    position: 'absolute',
    bottom: 24,
    alignSelf: 'center',
    paddingHorizontal: 24,
    paddingVertical: 12,
    borderRadius: 999,
  },
});
