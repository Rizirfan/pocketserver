import React, { useCallback, useEffect, useMemo, useState } from 'react';
import {
  FlatList,
  Image,
  Pressable,
  RefreshControl,
  StyleSheet,
  Text,
  useWindowDimensions,
  View,
} from 'react-native';
import { Stack } from 'expo-router';
import { useSafeAreaInsets } from 'react-native-safe-area-context';
import { showAppAlert } from '@/components/AppAlert';
import { EmptyState } from '@/components/EmptyState';
import { CheckCircleIcon, TrashIcon } from '@/components/Icons';
import type { TrashedMediaEntry } from '@/native/pocketGalleryNative';
import { useGallery } from '@/store/galleryStore';
import { useAppTheme } from '@/theme/ThemeProvider';
import { MIN_TOUCH_TARGET } from '@/theme/tokens';
import { formatDuration } from '@/utils/format';

const TILE_GAP = 2;

function shortDaysRemaining(expiresAtSec: number): string {
  const nowSec = Math.floor(Date.now() / 1000);
  const diffDays = Math.ceil((expiresAtSec - nowSec) / 86400);
  if (diffDays <= 0) return '0d';
  return `${diffDays}d`;
}

export default function TrashScreen() {
  const { theme } = useAppTheme();
  const insets = useSafeAreaInsets();
  const { width } = useWindowDimensions();
  const {
    trashItemsList,
    refreshTrash,
    restoreTrashedItems,
    permanentlyDeleteTrashedItems,
  } = useGallery();

  const [refreshing, setRefreshing] = useState(false);
  const [selectedIds, setSelectedIds] = useState<Set<string>>(new Set());

  useEffect(() => {
    refreshTrash().catch(() => {});
  }, [refreshTrash]);

  const numColumns = useMemo(() => {
    if (width >= 900) return 6;
    if (width >= 640) return 4;
    return 3;
  }, [width]);

  const tileSize = useMemo(() => {
    const totalGaps = TILE_GAP * (numColumns - 1);
    return Math.floor((width - totalGaps) / numColumns);
  }, [numColumns, width]);

  const selectionMode = selectedIds.size > 0;
  const selectedItems = useMemo(
    () => trashItemsList.filter((item) => selectedIds.has(item.id)),
    [selectedIds, trashItemsList]
  );

  const toggleSelect = useCallback((id: string) => {
    setSelectedIds((prev) => {
      const next = new Set(prev);
      if (next.has(id)) next.delete(id);
      else next.add(id);
      return next;
    });
  }, []);

  const confirmDeleteItems = useCallback(
    (items: TrashedMediaEntry[], title: string, message: string) => {
      showAppAlert(
        title,
        message,
        [
          { text: 'Cancel', style: 'cancel' },
          {
            text: 'Delete Forever',
            style: 'destructive',
            onPress: () => {
              permanentlyDeleteTrashedItems(items)
                .then(() => setSelectedIds(new Set()))
                .catch(() => {});
            },
          },
        ],
        {
          thumbnails: items.slice(0, 4).map((i) => ({
            uri: i.contentUri,
            mediaType: i.mediaType,
          })),
          totalCount: items.length,
        }
      );
    },
    [permanentlyDeleteTrashedItems]
  );

  const handleEmptyTrash = () => {
    if (trashItemsList.length === 0) return;
    confirmDeleteItems(
      trashItemsList,
      'Empty Trash?',
      `Permanently delete ${trashItemsList.length} ${trashItemsList.length === 1 ? 'item' : 'items'}? This cannot be undone.`
    );
  };

  const handlePressTile = (item: TrashedMediaEntry) => {
    if (selectionMode) {
      toggleSelect(item.id);
      return;
    }
    showAppAlert(
      item.filename,
      `${shortDaysRemaining(item.expiresAt)} left before automatic permanent deletion.`,
      [
        {
          text: 'Restore',
          onPress: () => {
            restoreTrashedItems([item]).catch(() => {});
          },
        },
        {
          text: 'Delete Forever',
          style: 'destructive',
          onPress: () => {
            permanentlyDeleteTrashedItems([item]).catch(() => {});
          },
        },
      ],
      {
        thumbnails: [{ uri: item.contentUri, mediaType: item.mediaType }],
        totalCount: 1,
      }
    );
  };

  return (
    <View style={[styles.screen, { backgroundColor: theme.colors.background }]}>
      <Stack.Screen
        options={{
          title: selectionMode ? `${selectedIds.size} Selected` : 'Trash',
          headerRight:
            selectionMode
              ? () => (
                  <Pressable
                    accessibilityRole="button"
                    onPress={() => setSelectedIds(new Set())}
                    style={styles.headerAction}
                  >
                    <Text style={[theme.typography.calloutMedium, { color: theme.colors.accent }]}>
                      Done
                    </Text>
                  </Pressable>
                )
              : trashItemsList.length > 0
                ? () => (
                    <Pressable
                      accessibilityRole="button"
                      onPress={handleEmptyTrash}
                      style={styles.headerAction}
                    >
                      <Text
                        style={[
                          theme.typography.calloutMedium,
                          { color: theme.colors.danger },
                        ]}
                      >
                        Empty
                      </Text>
                    </Pressable>
                  )
                : undefined,
        }}
      />

      {trashItemsList.length === 0 ? (
        <EmptyState
          icon={<TrashIcon color={theme.colors.accent} size={28} />}
          title="Trash Is Empty"
          description="Deleted photos and videos stay here for 30 days before permanent deletion."
        />
      ) : (
        <FlatList
          data={trashItemsList}
          key={`trash-grid-${numColumns}`}
          numColumns={numColumns}
          keyExtractor={(item) => item.id}
          ListHeaderComponent={
            <Text
              style={[
                theme.typography.caption,
                {
                  color: theme.colors.textSecondary,
                  paddingHorizontal: 14,
                  paddingVertical: 10,
                },
              ]}
            >
              Photos and videos in Trash are permanently deleted after 30 days.
            </Text>
          }
          contentContainerStyle={{
            paddingBottom: (selectionMode ? 96 : 24) + insets.bottom,
          }}
          columnWrapperStyle={{ gap: TILE_GAP, marginBottom: TILE_GAP }}
          refreshControl={
            <RefreshControl
              refreshing={refreshing}
              onRefresh={() => {
                setRefreshing(true);
                refreshTrash()
                  .finally(() => setRefreshing(false))
                  .catch(() => setRefreshing(false));
              }}
              tintColor={theme.colors.accent}
            />
          }
          renderItem={({ item }) => {
            const selected = selectedIds.has(item.id);
            return (
              <Pressable
                accessibilityRole="button"
                accessibilityLabel={item.filename}
                onPress={() => handlePressTile(item)}
                onLongPress={() => toggleSelect(item.id)}
                delayLongPress={240}
                style={{
                  width: tileSize,
                  height: tileSize,
                  backgroundColor: theme.colors.surfaceSubtle,
                  overflow: 'hidden',
                }}
              >
                <Image
                  source={{ uri: item.contentUri }}
                  style={[styles.tileImage, selected && styles.tileSelected]}
                  resizeMode="cover"
                  fadeDuration={0}
                />

                <View style={styles.daysBadge}>
                  <Text style={styles.daysText}>{shortDaysRemaining(item.expiresAt)}</Text>
                </View>

                {item.mediaType === 'video' && item.duration > 0 ? (
                  <View style={styles.videoBadge}>
                    <Text style={styles.daysText}>{formatDuration(item.duration)}</Text>
                  </View>
                ) : null}

                {selectionMode ? (
                  <View style={styles.checkWrap}>
                    <CheckCircleIcon
                      color={selected ? theme.colors.accent : '#FFFFFF'}
                      size={22}
                      filled={selected}
                    />
                  </View>
                ) : null}
              </Pressable>
            );
          }}
        />
      )}

      {selectionMode ? (
        <View
          style={[
            styles.bottomBar,
            {
              backgroundColor: theme.colors.surface,
              borderColor: theme.colors.border,
              marginBottom: Math.max(insets.bottom, 12),
            },
          ]}
        >
          <Pressable
            accessibilityRole="button"
            onPress={() => {
              restoreTrashedItems(selectedItems)
                .then(() => setSelectedIds(new Set()))
                .catch(() => {});
            }}
            style={styles.bottomAction}
          >
            <Text style={[theme.typography.calloutMedium, { color: theme.colors.accent }]}>
              Restore ({selectedItems.length})
            </Text>
          </Pressable>
          <View style={[styles.divider, { backgroundColor: theme.colors.separator }]} />
          <Pressable
            accessibilityRole="button"
            onPress={() =>
              confirmDeleteItems(
                selectedItems,
                `Delete ${selectedItems.length} ${selectedItems.length === 1 ? 'item' : 'items'}?`,
                'These items will be permanently removed from your device.'
              )
            }
            style={styles.bottomAction}
          >
            <Text style={[theme.typography.calloutMedium, { color: theme.colors.danger }]}>
              Delete Forever
            </Text>
          </Pressable>
        </View>
      ) : null}
    </View>
  );
}

const styles = StyleSheet.create({
  screen: {
    flex: 1,
  },
  headerAction: {
    minHeight: MIN_TOUCH_TARGET,
    paddingHorizontal: 10,
    justifyContent: 'center',
  },
  tileImage: {
    width: '100%',
    height: '100%',
  },
  tileSelected: {
    opacity: 0.72,
    transform: [{ scale: 0.92 }],
  },
  daysBadge: {
    position: 'absolute',
    bottom: 5,
    left: 5,
    paddingHorizontal: 6,
    paddingVertical: 2,
    borderRadius: 6,
    backgroundColor: 'rgba(0,0,0,0.62)',
  },
  videoBadge: {
    position: 'absolute',
    bottom: 5,
    right: 5,
    paddingHorizontal: 6,
    paddingVertical: 2,
    borderRadius: 6,
    backgroundColor: 'rgba(0,0,0,0.62)',
  },
  daysText: {
    color: '#FFFFFF',
    fontSize: 11,
    fontWeight: '600',
  },
  checkWrap: {
    position: 'absolute',
    top: 6,
    right: 6,
  },
  bottomBar: {
    position: 'absolute',
    left: 20,
    right: 20,
    bottom: 0,
    height: 52,
    borderRadius: 999,
    borderWidth: 1,
    flexDirection: 'row',
    alignItems: 'center',
    elevation: 8,
  },
  bottomAction: {
    flex: 1,
    height: '100%',
    alignItems: 'center',
    justifyContent: 'center',
  },
  divider: {
    width: 1,
    height: 24,
  },
});
