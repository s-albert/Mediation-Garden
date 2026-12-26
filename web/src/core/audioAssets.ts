export interface AudioAsset {
  index: number;
  label: string;
  file: string;
  url: string;
}

export const BUNDLED_AUDIO: readonly AudioAsset[] = [
  { index: 0, label: 'Tiny singing bowl', file: 'BellHigh.wav', url: './audio/BellHigh.wav' },
  { index: 1, label: 'Big singing bowl', file: 'Bell.wav', url: './audio/Bell.wav' },
  { index: 2, label: 'Mokugyo crescendo', file: 'mokugyocres.wav', url: './audio/mokugyocres.wav' },
  { index: 3, label: 'Mokugyo single-beat', file: 'Mokugyo.wav', url: './audio/Mokugyo.wav' },
  { index: 4, label: 'Woodblock', file: 'Wood.wav', url: './audio/Wood.wav' },
] as const;
