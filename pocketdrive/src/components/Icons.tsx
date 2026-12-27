import React from 'react';
import Svg, { Circle, Path, Rect, Line, Polygon } from 'react-native-svg';

export interface IconProps {
  color: string;
  size?: number;
  filled?: boolean;
}

export function FolderIcon({ color, size = 24, filled = true }: IconProps) {
  return (
    <Svg width={size} height={size} viewBox="0 0 24 24" fill="none">
      <Path
        d="M3.5 6.5C3.5 5.4 4.4 4.5 5.5 4.5H9.6C10.2 4.5 10.8 4.8 11.2 5.3L12.4 6.8H18.5C19.6 6.8 20.5 7.7 20.5 8.8V17.5C20.5 18.6 19.6 19.5 18.5 19.5H5.5C4.4 19.5 3.5 18.6 3.5 17.5V6.5Z"
        fill={filled ? color : 'none'}
        fillOpacity={filled ? 0.18 : 0}
        stroke={color}
        strokeWidth={1.8}
        strokeLinejoin="round"
      />
    </Svg>
  );
}

export function FileDocIcon({ color, size = 22 }: IconProps) {
  return (
    <Svg width={size} height={size} viewBox="0 0 24 24" fill="none">
      <Path
        d="M6.5 3.5H13.8L18.5 8.2V19.5C18.5 20.1 18.1 20.5 17.5 20.5H6.5C5.9 20.5 5.5 20.1 5.5 19.5V4.5C5.5 3.9 5.9 3.5 6.5 3.5Z"
        stroke={color}
        strokeWidth={1.8}
        strokeLinejoin="round"
      />
      <Path d="M13.5 3.8V8.5H18.2" stroke={color} strokeWidth={1.8} strokeLinejoin="round" />
      <Line x1="8.5" y1="12.5" x2="15.5" y2="12.5" stroke={color} strokeWidth={1.7} strokeLinecap="round" />
      <Line x1="8.5" y1="16" x2="13.5" y2="16" stroke={color} strokeWidth={1.7} strokeLinecap="round" />
    </Svg>
  );
}

export function FilmIcon({ color, size = 22 }: IconProps) {
  return (
    <Svg width={size} height={size} viewBox="0 0 24 24" fill="none">
      <Rect x="3" y="4.5" width="18" height="15" rx="3" stroke={color} strokeWidth={1.8} />
      <Polygon points="10,9 16,12 10,15" fill={color} />
    </Svg>
  );
}

export function MusicIcon({ color, size = 22 }: IconProps) {
  return (
    <Svg width={size} height={size} viewBox="0 0 24 24" fill="none">
      <Path
        d="M9 17.5V6.5L19 4.5V15.5"
        stroke={color}
        strokeWidth={1.8}
        strokeLinecap="round"
        strokeLinejoin="round"
      />
      <Circle cx="6.8" cy="17.5" r="2.3" stroke={color} strokeWidth={1.8} />
      <Circle cx="16.8" cy="15.5" r="2.3" stroke={color} strokeWidth={1.8} />
    </Svg>
  );
}

export function ImageIcon({ color, size = 22 }: IconProps) {
  return (
    <Svg width={size} height={size} viewBox="0 0 24 24" fill="none">
      <Rect x="3.5" y="4.5" width="17" height="15" rx="3" stroke={color} strokeWidth={1.8} />
      <Circle cx="9" cy="9.5" r="1.5" fill={color} />
      <Path
        d="M5 17L9.5 12.5L13 16L15.8 13.4L19 17"
        stroke={color}
        strokeWidth={1.8}
        strokeLinecap="round"
        strokeLinejoin="round"
      />
    </Svg>
  );
}

export function ZipIcon({ color, size = 22 }: IconProps) {
  return (
    <Svg width={size} height={size} viewBox="0 0 24 24" fill="none">
      <Rect x="4.5" y="3.5" width="15" height="17" rx="2.5" stroke={color} strokeWidth={1.8} />
      <Line x1="12" y1="5.5" x2="12" y2="14.5" stroke={color} strokeWidth={1.8} strokeDasharray="2 2" />
      <Rect x="10" y="14.5" width="4" height="3.5" rx="1" fill={color} />
    </Svg>
  );
}

export function PlusIcon({ color, size = 22 }: IconProps) {
  return (
    <Svg width={size} height={size} viewBox="0 0 24 24" fill="none">
      <Line x1="12" y1="5" x2="12" y2="19" stroke={color} strokeWidth={2.2} strokeLinecap="round" />
      <Line x1="5" y1="12" x2="19" y2="12" stroke={color} strokeWidth={2.2} strokeLinecap="round" />
    </Svg>
  );
}

export function SearchIcon({ color, size = 20 }: IconProps) {
  return (
    <Svg width={size} height={size} viewBox="0 0 24 24" fill="none">
      <Circle cx="11" cy="11" r="6.5" stroke={color} strokeWidth={1.9} />
      <Line x1="16" y1="16" x2="20.5" y2="20.5" stroke={color} strokeWidth={2} strokeLinecap="round" />
    </Svg>
  );
}

export function CloseIcon({ color, size = 20 }: IconProps) {
  return (
    <Svg width={size} height={size} viewBox="0 0 24 24" fill="none">
      <Line x1="6" y1="6" x2="18" y2="18" stroke={color} strokeWidth={2} strokeLinecap="round" />
      <Line x1="18" y1="6" x2="6" y2="18" stroke={color} strokeWidth={2} strokeLinecap="round" />
    </Svg>
  );
}

export function BackIcon({ color, size = 22 }: IconProps) {
  return (
    <Svg width={size} height={size} viewBox="0 0 24 24" fill="none">
      <Path
        d="M15 5.5L8.5 12L15 18.5"
        stroke={color}
        strokeWidth={2.1}
        strokeLinecap="round"
        strokeLinejoin="round"
      />
    </Svg>
  );
}

export function StarIcon({ color, size = 18, filled = false }: IconProps) {
  return (
    <Svg width={size} height={size} viewBox="0 0 24 24" fill="none">
      <Path
        d="M12 3.5L14.6 8.8L20.5 9.6L16.2 13.8L17.2 19.6L12 16.9L6.8 19.6L7.8 13.8L3.5 9.6L9.4 8.8L12 3.5Z"
        fill={filled ? color : 'none'}
        stroke={color}
        strokeWidth={1.8}
        strokeLinejoin="round"
      />
    </Svg>
  );
}

export function PlayIcon({ color, size = 20 }: IconProps) {
  return (
    <Svg width={size} height={size} viewBox="0 0 24 24" fill="none">
      <Polygon points="7,5 19,12 7,19" fill={color} />
    </Svg>
  );
}

export function PauseIcon({ color, size = 20 }: IconProps) {
  return (
    <Svg width={size} height={size} viewBox="0 0 24 24" fill="none">
      <Rect x="6.5" y="5" width="4" height="14" rx="1.2" fill={color} />
      <Rect x="13.5" y="5" width="4" height="14" rx="1.2" fill={color} />
    </Svg>
  );
}

export function GridIcon({ color, size = 20 }: IconProps) {
  return (
    <Svg width={size} height={size} viewBox="0 0 24 24" fill="none">
      <Rect x="4" y="4" width="6.5" height="6.5" rx="1.5" stroke={color} strokeWidth={1.8} />
      <Rect x="13.5" y="4" width="6.5" height="6.5" rx="1.5" stroke={color} strokeWidth={1.8} />
      <Rect x="4" y="13.5" width="6.5" height="6.5" rx="1.5" stroke={color} strokeWidth={1.8} />
      <Rect x="13.5" y="13.5" width="6.5" height="6.5" rx="1.5" stroke={color} strokeWidth={1.8} />
    </Svg>
  );
}

export function ListIcon({ color, size = 20 }: IconProps) {
  return (
    <Svg width={size} height={size} viewBox="0 0 24 24" fill="none">
      <Line x1="8" y1="6.5" x2="20" y2="6.5" stroke={color} strokeWidth={1.9} strokeLinecap="round" />
      <Line x1="8" y1="12" x2="20" y2="12" stroke={color} strokeWidth={1.9} strokeLinecap="round" />
      <Line x1="8" y1="17.5" x2="20" y2="17.5" stroke={color} strokeWidth={1.9} strokeLinecap="round" />
      <Circle cx="4.5" cy="6.5" r="1.2" fill={color} />
      <Circle cx="4.5" cy="12" r="1.2" fill={color} />
      <Circle cx="4.5" cy="17.5" r="1.2" fill={color} />
    </Svg>
  );
}

export function MoreIcon({ color, size = 20 }: IconProps) {
  return (
    <Svg width={size} height={size} viewBox="0 0 24 24" fill="none">
      <Circle cx="6" cy="12" r="1.6" fill={color} />
      <Circle cx="12" cy="12" r="1.6" fill={color} />
      <Circle cx="18" cy="12" r="1.6" fill={color} />
    </Svg>
  );
}

export function TransferIcon({ color, size = 20 }: IconProps) {
  return (
    <Svg width={size} height={size} viewBox="0 0 24 24" fill="none">
      <Path d="M7 16V5M7 5L3.5 8.5M7 5L10.5 8.5" stroke={color} strokeWidth={1.9} strokeLinecap="round" strokeLinejoin="round" />
      <Path d="M17 8V19M17 19L13.5 15.5M17 19L20.5 15.5" stroke={color} strokeWidth={1.9} strokeLinecap="round" strokeLinejoin="round" />
    </Svg>
  );
}

export function QrIcon({ color, size = 20 }: IconProps) {
  return (
    <Svg width={size} height={size} viewBox="0 0 24 24" fill="none">
      <Rect x="4" y="4" width="6" height="6" rx="1.2" stroke={color} strokeWidth={1.8} />
      <Rect x="14" y="4" width="6" height="6" rx="1.2" stroke={color} strokeWidth={1.8} />
      <Rect x="4" y="14" width="6" height="6" rx="1.2" stroke={color} strokeWidth={1.8} />
      <Rect x="14.5" y="14.5" width="2.2" height="2.2" fill={color} />
      <Rect x="18" y="18" width="2.2" height="2.2" fill={color} />
      <Rect x="18" y="14.5" width="2.2" height="2.2" fill={color} />
      <Rect x="14.5" y="18" width="2.2" height="2.2" fill={color} />
    </Svg>
  );
}

export function DownloadIcon({ color, size = 20 }: IconProps) {
  return (
    <Svg width={size} height={size} viewBox="0 0 24 24" fill="none">
      <Path d="M12 4.5V15.5M12 15.5L7.5 11M12 15.5L16.5 11" stroke={color} strokeWidth={1.9} strokeLinecap="round" strokeLinejoin="round" />
      <Path d="M4.5 18.5H19.5" stroke={color} strokeWidth={1.9} strokeLinecap="round" />
    </Svg>
  );
}

export function EditIcon({ color, size = 20 }: IconProps) {
  return (
    <Svg width={size} height={size} viewBox="0 0 24 24" fill="none">
      <Path
        d="M4.5 19.5H8.5L18.8 9.2C19.4 8.6 19.4 7.6 18.8 7L17 5.2C16.4 4.6 15.4 4.6 14.8 5.2L4.5 15.5V19.5Z"
        stroke={color}
        strokeWidth={1.8}
        strokeLinejoin="round"
      />
    </Svg>
  );
}

export function ShareIcon({ color, size = 20 }: IconProps) {
  return (
    <Svg width={size} height={size} viewBox="0 0 24 24" fill="none">
      <Path d="M12 15V4.5M12 4.5L8 8.5M12 4.5L16 8.5" stroke={color} strokeWidth={1.9} strokeLinecap="round" strokeLinejoin="round" />
      <Path d="M5 13.5V18.5C5 19.3 5.7 20 6.5 20H17.5C18.3 20 19 19.3 19 18.5V13.5" stroke={color} strokeWidth={1.9} strokeLinecap="round" />
    </Svg>
  );
}

export function TrashIcon({ color, size = 20 }: IconProps) {
  return (
    <Svg width={size} height={size} viewBox="0 0 24 24" fill="none">
      <Path d="M4.5 7H19.5M9.5 4.5H14.5M7.5 7V18.5C7.5 19.3 8.2 20 9 20H15C15.8 20 16.5 19.3 16.5 18.5V7" stroke={color} strokeWidth={1.8} strokeLinecap="round" strokeLinejoin="round" />
    </Svg>
  );
}

export function CheckCircleIcon({ color, size = 20, filled = false }: IconProps) {
  return (
    <Svg width={size} height={size} viewBox="0 0 24 24" fill="none">
      <Circle cx="12" cy="12" r="9" fill={filled ? color : 'none'} stroke={color} strokeWidth={1.8} />
      <Path d="M8.5 12.2L10.8 14.5L15.8 9.5" stroke={filled ? '#FFFFFF' : color} strokeWidth={2} strokeLinecap="round" strokeLinejoin="round" />
    </Svg>
  );
}

export function ExpandIcon({ color, size = 20 }: IconProps) {
  return (
    <Svg width={size} height={size} viewBox="0 0 24 24" fill="none">
      <Path d="M15 4.5H19.5V9M9 19.5H4.5V15M19.5 4.5L14 10M4.5 19.5L10 14" stroke={color} strokeWidth={1.9} strokeLinecap="round" strokeLinejoin="round" />
    </Svg>
  );
}

export function SkipIcon({ color, size = 20, forward = true }: IconProps & { forward?: boolean }) {
  return (
    <Svg width={size} height={size} viewBox="0 0 24 24" fill="none">
      {forward ? (
        <Path d="M14 5L19 10L14 15M19 10H11C7.5 10 5 12.5 5 16" stroke={color} strokeWidth={1.9} strokeLinecap="round" strokeLinejoin="round" />
      ) : (
        <Path d="M10 5L5 10L10 15M5 10H13C16.5 10 19 12.5 19 16" stroke={color} strokeWidth={1.9} strokeLinecap="round" strokeLinejoin="round" />
      )}
    </Svg>
  );
}
