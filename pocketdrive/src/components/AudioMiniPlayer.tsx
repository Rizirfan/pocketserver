import React, { useState } from 'react';
import {
  Modal,
  Pressable,
  StyleSheet,
  Text,
  View,
} from 'react-native';
import { useSafeAreaInsets } from 'react-native-safe-area-context';
import {
  CloseIcon,
  MusicIcon,
  PauseIcon,
  PlayIcon,
  SkipIcon,
} from '@/components/Icons';
import { useDrive } from '@/store/driveStore';
import { useAppTheme } from '@/theme/ThemeProvider';
import { formatDurationMs } from '@/utils/format';

const SPEEDS = [0.75, 1.0, 1.25, 1.5, 2.0];

export function AudioMiniPlayer() {
  const { theme } = useAppTheme();
  const insets = useSafeAreaInsets();
  const {
    audioState,
    toggleAudioPause,
    seekAudio,
    setAudioSpeed,
    stopAudio,
  } = useDrive();

  const [expanded, setExpanded] = useState(false);
  const [speedIdx, setSpeedIdx] = useState(1);
  const [trackWidth, setTrackWidth] = useState(0);

  if (!audioState.active) return null;

  const progress =
    audioState.durationMs > 0
      ? Math.min(1, Math.max(0, audioState.positionMs / audioState.durationMs))
      : 0;

  const cycleSpeed = () => {
    const next = (speedIdx + 1) % SPEEDS.length;
    setSpeedIdx(next);
    setAudioSpeed(SPEEDS[next]).catch(() => {});
  };

  return (
    <>
      {/* Persistent Apple Music-style Floating Mini-Player */}
      <View
        style={[
          styles.miniWrap,
          {
            bottom: Math.max(insets.bottom, 12) + 8,
            backgroundColor: theme.colors.surfaceElevated,
            borderColor: theme.colors.border,
          },
        ]}
      >
        <View style={[styles.progressLineBg, { backgroundColor: theme.colors.surfaceSubtle }]}>
          <View
            style={[
              styles.progressLineFill,
              { width: `${progress * 100}%`, backgroundColor: theme.colors.accent },
            ]}
          />
        </View>
        <Pressable style={styles.miniRow} onPress={() => setExpanded(true)}>
          <View style={[styles.miniArt, { backgroundColor: theme.colors.accentSubtle }]}>
            <MusicIcon color={theme.colors.accent} size={20} />
          </View>
          <View style={styles.miniMeta}>
            <Text style={[styles.miniTitle, { color: theme.colors.textPrimary }]} numberOfLines={1}>
              {audioState.title || 'Audio Track'}
            </Text>
            <Text style={[styles.miniSub, { color: theme.colors.textSecondary }]} numberOfLines={1}>
              {audioState.error
                ? audioState.error
                : `${formatDurationMs(audioState.positionMs)} / ${formatDurationMs(audioState.durationMs)}`}
            </Text>
          </View>
          <Pressable
            onPress={() => toggleAudioPause().catch(() => {})}
            hitSlop={10}
            style={[styles.miniBtn, { backgroundColor: theme.colors.accentSubtle }]}
          >
            {audioState.isPlaying ? (
              <PauseIcon color={theme.colors.accent} size={18} />
            ) : (
              <PlayIcon color={theme.colors.accent} size={18} />
            )}
          </Pressable>
          <Pressable
            onPress={() => stopAudio().catch(() => {})}
            hitSlop={10}
            style={styles.miniClose}
          >
            <CloseIcon color={theme.colors.textSecondary} size={18} />
          </Pressable>
        </Pressable>
      </View>

      {/* Full Apple-Style Audio Player Modal */}
      <Modal
        visible={expanded}
        animationType="slide"
        transparent
        onRequestClose={() => setExpanded(false)}
      >
        <View style={[styles.modalBackdrop, { backgroundColor: theme.colors.scrim }]}>
          <View
            style={[
              styles.sheet,
              {
                backgroundColor: theme.colors.surface,
                paddingBottom: Math.max(insets.bottom, 24),
              },
            ]}
          >
            <View style={[styles.handle, { backgroundColor: theme.colors.surfaceSubtle }]} />

            <View style={styles.sheetTop}>
              <Text style={[styles.sheetHeader, { color: theme.colors.textSecondary }]}>
                Now Playing
              </Text>
              <Pressable onPress={() => setExpanded(false)} hitSlop={10}>
                <CloseIcon color={theme.colors.textSecondary} size={22} />
              </Pressable>
            </View>

            <View style={[styles.bigArt, { backgroundColor: theme.colors.accentSubtle }]}>
              <MusicIcon color={theme.colors.accent} size={64} />
            </View>

            <Text style={[styles.fullTitle, { color: theme.colors.textPrimary }]} numberOfLines={2}>
              {audioState.title || 'Audio Track'}
            </Text>

            {/* Interactive Scrubber */}
            <View
              style={styles.scrubberWrap}
              onLayout={(e) => setTrackWidth(e.nativeEvent.layout.width)}
            >
              <Pressable
                style={[styles.scrubberTrack, { backgroundColor: theme.colors.surfaceSubtle }]}
                onPress={(e) => {
                  if (trackWidth > 0 && audioState.durationMs > 0) {
                    const ratio = Math.max(0, Math.min(1, e.nativeEvent.locationX / trackWidth));
                    seekAudio(ratio * audioState.durationMs).catch(() => {});
                  }
                }}
              >
                <View
                  style={[
                    styles.scrubberFill,
                    { width: `${progress * 100}%`, backgroundColor: theme.colors.accent },
                  ]}
                />
              </Pressable>
              <View style={styles.timeRow}>
                <Text style={[styles.timeText, { color: theme.colors.textSecondary }]}>
                  {formatDurationMs(audioState.positionMs)}
                </Text>
                <Text style={[styles.timeText, { color: theme.colors.textSecondary }]}>
                  {formatDurationMs(audioState.durationMs)}
                </Text>
              </View>
            </View>

            {/* Controls */}
            <View style={styles.controlsRow}>
              <Pressable
                onPress={cycleSpeed}
                style={[styles.speedPill, { backgroundColor: theme.colors.surfaceSubtle }]}
              >
                <Text style={[styles.speedText, { color: theme.colors.textPrimary }]}>
                  {SPEEDS[speedIdx]}×
                </Text>
              </Pressable>

              <Pressable
                onPress={() => seekAudio(Math.max(0, audioState.positionMs - 15_000)).catch(() => {})}
                style={styles.skipBtn}
              >
                <SkipIcon color={theme.colors.textPrimary} size={26} forward={false} />
              </Pressable>

              <Pressable
                onPress={() => toggleAudioPause().catch(() => {})}
                style={[styles.bigPlayBtn, { backgroundColor: theme.colors.accent }]}
              >
                {audioState.isPlaying ? (
                  <PauseIcon color="#FFFFFF" size={28} />
                ) : (
                  <PlayIcon color="#FFFFFF" size={28} />
                )}
              </Pressable>

              <Pressable
                onPress={() =>
                  seekAudio(Math.min(audioState.durationMs, audioState.positionMs + 15_000)).catch(
                    () => {}
                  )
                }
                style={styles.skipBtn}
              >
                <SkipIcon color={theme.colors.textPrimary} size={26} forward />
              </Pressable>

              <Pressable
                onPress={() => {
                  setExpanded(false);
                  stopAudio().catch(() => {});
                }}
                style={[styles.speedPill, { backgroundColor: theme.colors.surfaceSubtle }]}
              >
                <Text style={[styles.speedText, { color: theme.colors.danger }]}>Stop</Text>
              </Pressable>
            </View>
          </View>
        </View>
      </Modal>
    </>
  );
}

const styles = StyleSheet.create({
  miniWrap: {
    position: 'absolute',
    left: 14,
    right: 14,
    borderRadius: 16,
    borderWidth: 1,
    overflow: 'hidden',
    elevation: 8,
    shadowColor: '#000',
    shadowOpacity: 0.14,
    shadowRadius: 12,
    shadowOffset: { width: 0, height: 4 },
  },
  progressLineBg: {
    height: 2.5,
    width: '100%',
  },
  progressLineFill: {
    height: '100%',
  },
  miniRow: {
    flexDirection: 'row',
    alignItems: 'center',
    paddingHorizontal: 12,
    paddingVertical: 10,
    gap: 10,
  },
  miniArt: {
    width: 38,
    height: 38,
    borderRadius: 10,
    justifyContent: 'center',
    alignItems: 'center',
  },
  miniMeta: {
    flex: 1,
  },
  miniTitle: {
    fontSize: 14,
    fontWeight: '600',
  },
  miniSub: {
    fontSize: 12,
    marginTop: 1,
  },
  miniBtn: {
    width: 36,
    height: 36,
    borderRadius: 18,
    justifyContent: 'center',
    alignItems: 'center',
  },
  miniClose: {
    width: 32,
    height: 32,
    justifyContent: 'center',
    alignItems: 'center',
  },
  modalBackdrop: {
    flex: 1,
    justifyContent: 'flex-end',
  },
  sheet: {
    borderTopLeftRadius: 28,
    borderTopRightRadius: 28,
    paddingHorizontal: 24,
    paddingTop: 12,
    alignItems: 'center',
  },
  handle: {
    width: 40,
    height: 4,
    borderRadius: 2,
    marginBottom: 14,
  },
  sheetTop: {
    width: '100%',
    flexDirection: 'row',
    justifyContent: 'space-between',
    alignItems: 'center',
    marginBottom: 20,
  },
  sheetHeader: {
    fontSize: 13,
    fontWeight: '600',
    textTransform: 'uppercase',
    letterSpacing: 0.8,
  },
  bigArt: {
    width: 170,
    height: 170,
    borderRadius: 28,
    justifyContent: 'center',
    alignItems: 'center',
    marginBottom: 20,
  },
  fullTitle: {
    fontSize: 18,
    fontWeight: '700',
    textAlign: 'center',
    marginBottom: 20,
  },
  scrubberWrap: {
    width: '100%',
    marginBottom: 20,
  },
  scrubberTrack: {
    height: 8,
    borderRadius: 4,
    overflow: 'hidden',
  },
  scrubberFill: {
    height: '100%',
    borderRadius: 4,
  },
  timeRow: {
    flexDirection: 'row',
    justifyContent: 'space-between',
    marginTop: 6,
  },
  timeText: {
    fontSize: 12,
    fontWeight: '500',
  },
  controlsRow: {
    width: '100%',
    flexDirection: 'row',
    alignItems: 'center',
    justifyContent: 'space-between',
    paddingHorizontal: 8,
  },
  speedPill: {
    paddingHorizontal: 12,
    paddingVertical: 8,
    borderRadius: 999,
  },
  speedText: {
    fontSize: 13,
    fontWeight: '700',
  },
  skipBtn: {
    width: 48,
    height: 48,
    justifyContent: 'center',
    alignItems: 'center',
  },
  bigPlayBtn: {
    width: 64,
    height: 64,
    borderRadius: 32,
    justifyContent: 'center',
    alignItems: 'center',
  },
});
