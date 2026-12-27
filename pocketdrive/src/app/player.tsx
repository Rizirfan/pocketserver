import React, { useEffect, useMemo, useRef, useState } from 'react';
import {
  ActivityIndicator,
  Pressable,
  StyleSheet,
  Text,
  View,
} from 'react-native';
import { router, useLocalSearchParams } from 'expo-router';
import { StatusBar } from 'expo-status-bar';
import { useSafeAreaInsets } from 'react-native-safe-area-context';
import {
  BackIcon,
  ExpandIcon,
  PauseIcon,
  PlayIcon,
  SkipIcon,
} from '@/components/Icons';
import {
  openExternalApp,
  PocketDriveVideoView,
  setFullscreenLandscape,
  setImmersiveBars,
} from '@/native/pocketDriveNative';
import { useDrive } from '@/store/driveStore';
import { formatDurationMs } from '@/utils/format';

const SPEEDS = [0.75, 1.0, 1.25, 1.5, 2.0];

export default function CinemaPlayerScreen() {
  const params = useLocalSearchParams<{
    url?: string;
    title?: string;
    movieName?: string;
    ext?: string;
    startMs?: string;
    useAuth?: string;
  }>();
  const insets = useSafeAreaInsets();
  const { token, saveMovieProgress, stopAudio } = useDrive();

  const streamUrl = params.url ?? '';
  const title = params.title ?? 'Video';
  const movieName = params.movieName ?? '';
  const ext = params.ext ?? 'mp4';
  const initialMs = Number(params.startMs ?? 0) || 0;
  const useAuth = params.useAuth === '1';

  const [chromeVisible, setChromeVisible] = useState(true);
  const [paused, setPaused] = useState(false);
  const [landscape, setLandscape] = useState(false);
  const [fitCover, setFitCover] = useState(false);
  const [speedIdx, setSpeedIdx] = useState(1);
  const [seekTargetMs, setSeekTargetMs] = useState<number | undefined>(
    initialMs > 5000 ? initialMs : undefined
  );
  const [status, setStatus] = useState({
    isPlaying: false,
    positionMs: initialMs,
    durationMs: 0,
    isBuffering: true,
    error: null as string | null,
  });

  const [trackWidth, setTrackWidth] = useState(0);
  const latestPosRef = useRef({ pos: initialMs, dur: 0 });

  useEffect(() => {
    stopAudio().catch(() => {});
    setImmersiveBars(true).catch(() => {});
    return () => {
      setFullscreenLandscape(false).catch(() => {});
      setImmersiveBars(false).catch(() => {});
      if (movieName && latestPosRef.current.dur > 0) {
        saveMovieProgress(
          movieName,
          latestPosRef.current.pos,
          latestPosRef.current.dur
        ).catch(() => {});
      }
    };
  }, [movieName, saveMovieProgress, stopAudio]);

  // Periodically persist Continue Watching progress every 8s while playing
  useEffect(() => {
    if (!movieName) return;
    const timer = setInterval(() => {
      const { pos, dur } = latestPosRef.current;
      if (dur > 0 && pos > 5000) {
        saveMovieProgress(movieName, pos, dur).catch(() => {});
      }
    }, 8000);
    return () => clearInterval(timer);
  }, [movieName, saveMovieProgress]);

  const headersJson = useMemo(() => {
    if (!useAuth || !token) return null;
    return JSON.stringify({ Authorization: `Bearer ${token}` });
  }, [token, useAuth]);

  const progress =
    status.durationMs > 0
      ? Math.min(1, Math.max(0, status.positionMs / status.durationMs))
      : 0;

  const toggleLandscape = () => {
    const next = !landscape;
    setLandscape(next);
    setFullscreenLandscape(next).catch(() => {});
  };

  const cycleSpeed = () => {
    const next = (speedIdx + 1) % SPEEDS.length;
    setSpeedIdx(next);
  };

  const seekBy = (deltaMs: number) => {
    const target = Math.max(
      0,
      Math.min(status.durationMs || Number.MAX_SAFE_INTEGER, status.positionMs + deltaMs)
    );
    setSeekTargetMs(target);
  };

  return (
    <View style={styles.root}>
      <StatusBar hidden />
      <PocketDriveVideoView
        uri={streamUrl}
        paused={paused}
        seekToMs={seekTargetMs}
        playbackSpeed={SPEEDS[speedIdx]}
        fitCover={fitCover}
        headersJson={headersJson}
        style={StyleSheet.absoluteFill}
        onTap={() => setChromeVisible((v) => !v)}
        onStatus={(ev) => {
          const s = ev.nativeEvent;
          latestPosRef.current = { pos: s.positionMs, dur: s.durationMs };
          setStatus({
            isPlaying: s.isPlaying,
            positionMs: s.positionMs,
            durationMs: s.durationMs,
            isBuffering: Boolean(s.isBuffering),
            error: s.error ?? null,
          });
        }}
      />

      {status.isBuffering && !status.error ? (
        <View style={styles.centerOverlay} pointerEvents="none">
          <ActivityIndicator size="large" color="#FFFFFF" />
        </View>
      ) : null}

      {status.error ? (
        <View style={styles.errorBox}>
          <Text style={styles.errorTitle}>Playback error</Text>
          <Text style={styles.errorSub}>{status.error}</Text>
          <Pressable
            onPress={() => openExternalApp(streamUrl, title, `video/${ext || 'mp4'}`).catch(() => {})}
            style={styles.vlcBtn}
          >
            <Text style={styles.vlcText}>Open in VLC / External Player</Text>
          </Pressable>
        </View>
      ) : null}

      {chromeVisible ? (
        <>
          {/* Top Cinema Bar */}
          <View
            style={[
              styles.topBar,
              { paddingTop: Math.max(insets.top, 14) + 6 },
            ]}
          >
            <Pressable onPress={() => router.back()} style={styles.iconBtn} hitSlop={10}>
              <BackIcon color="#FFFFFF" size={24} />
            </Pressable>
            <Text style={styles.title} numberOfLines={1}>
              {title}
            </Text>
            <Pressable
              onPress={() => openExternalApp(streamUrl, title, `video/${ext || 'mp4'}`).catch(() => {})}
              style={styles.pillBtn}
            >
              <Text style={styles.pillText}>VLC</Text>
            </Pressable>
            <Pressable onPress={() => setFitCover((v) => !v)} style={styles.pillBtn}>
              <Text style={styles.pillText}>{fitCover ? 'Fill' : 'Fit'}</Text>
            </Pressable>
            <Pressable onPress={toggleLandscape} style={styles.iconBtn} hitSlop={10}>
              <ExpandIcon color="#FFFFFF" size={20} />
            </Pressable>
          </View>

          {/* Center Transport */}
          <View style={styles.centerControls} pointerEvents="box-none">
            <Pressable onPress={() => seekBy(-10_000)} style={styles.roundBtn}>
              <SkipIcon color="#FFFFFF" size={26} forward={false} />
            </Pressable>
            <Pressable onPress={() => setPaused((p) => !p)} style={styles.playMainBtn}>
              {paused || !status.isPlaying ? (
                <PlayIcon color="#000000" size={30} />
              ) : (
                <PauseIcon color="#000000" size={30} />
              )}
            </Pressable>
            <Pressable onPress={() => seekBy(10_000)} style={styles.roundBtn}>
              <SkipIcon color="#FFFFFF" size={26} forward />
            </Pressable>
          </View>

          {/* Bottom Scrubber */}
          <View
            style={[
              styles.bottomBar,
              { paddingBottom: Math.max(insets.bottom, 16) + 8 },
            ]}
          >
            <View
              style={styles.scrubberWrap}
              onLayout={(e) => setTrackWidth(e.nativeEvent.layout.width)}
            >
              <Pressable
                style={styles.track}
                onPress={(e) => {
                  if (trackWidth > 0 && status.durationMs > 0) {
                    const ratio = Math.max(0, Math.min(1, e.nativeEvent.locationX / trackWidth));
                    setSeekTargetMs(ratio * status.durationMs);
                  }
                }}
              >
                <View style={[styles.trackFill, { width: `${progress * 100}%` }]} />
              </Pressable>
            </View>
            <View style={styles.bottomMeta}>
              <Text style={styles.time}>
                {formatDurationMs(status.positionMs)} / {formatDurationMs(status.durationMs)}
              </Text>
              <Pressable onPress={cycleSpeed} style={styles.pillBtn}>
                <Text style={styles.pillText}>{SPEEDS[speedIdx]}×</Text>
              </Pressable>
            </View>
          </View>
        </>
      ) : null}
    </View>
  );
}

const styles = StyleSheet.create({
  root: { flex: 1, backgroundColor: '#000000' },
  centerOverlay: {
    position: 'absolute',
    top: 0,
    left: 0,
    right: 0,
    bottom: 0,
    justifyContent: 'center',
    alignItems: 'center',
  },
  topBar: {
    position: 'absolute',
    top: 0,
    left: 0,
    right: 0,
    flexDirection: 'row',
    alignItems: 'center',
    paddingHorizontal: 14,
    paddingBottom: 14,
    gap: 8,
    backgroundColor: 'rgba(0,0,0,0.55)',
  },
  iconBtn: {
    width: 42,
    height: 42,
    borderRadius: 21,
    justifyContent: 'center',
    alignItems: 'center',
  },
  title: {
    flex: 1,
    color: '#FFFFFF',
    fontSize: 15,
    fontWeight: '600',
  },
  pillBtn: {
    paddingHorizontal: 12,
    paddingVertical: 6,
    borderRadius: 999,
    backgroundColor: 'rgba(255,255,255,0.18)',
  },
  pillText: { color: '#FFFFFF', fontSize: 12, fontWeight: '700' },
  centerControls: {
    position: 'absolute',
    left: 0,
    right: 0,
    top: '44%',
    flexDirection: 'row',
    justifyContent: 'center',
    alignItems: 'center',
    gap: 34,
  },
  roundBtn: {
    width: 52,
    height: 52,
    borderRadius: 26,
    backgroundColor: 'rgba(0,0,0,0.55)',
    justifyContent: 'center',
    alignItems: 'center',
  },
  playMainBtn: {
    width: 68,
    height: 68,
    borderRadius: 34,
    backgroundColor: '#FFFFFF',
    justifyContent: 'center',
    alignItems: 'center',
  },
  bottomBar: {
    position: 'absolute',
    bottom: 0,
    left: 0,
    right: 0,
    paddingHorizontal: 18,
    paddingTop: 14,
    backgroundColor: 'rgba(0,0,0,0.62)',
    gap: 10,
  },
  scrubberWrap: { width: '100%' },
  track: {
    height: 8,
    borderRadius: 4,
    backgroundColor: 'rgba(255,255,255,0.28)',
    overflow: 'hidden',
  },
  trackFill: {
    height: '100%',
    backgroundColor: '#3B82F6',
    borderRadius: 4,
  },
  bottomMeta: {
    flexDirection: 'row',
    justifyContent: 'space-between',
    alignItems: 'center',
  },
  time: { color: '#E2E8F0', fontSize: 13, fontWeight: '600' },
  errorBox: {
    position: 'absolute',
    left: 24,
    right: 24,
    top: '38%',
    backgroundColor: '#14161A',
    borderRadius: 18,
    padding: 20,
    alignItems: 'center',
    gap: 10,
  },
  errorTitle: { color: '#FFFFFF', fontSize: 17, fontWeight: '700' },
  errorSub: { color: '#94A3B8', fontSize: 13, textAlign: 'center' },
  vlcBtn: {
    marginTop: 6,
    backgroundColor: '#2563EB',
    paddingHorizontal: 18,
    paddingVertical: 10,
    borderRadius: 999,
  },
  vlcText: { color: '#FFFFFF', fontWeight: '700', fontSize: 13 },
});
