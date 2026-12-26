export type GardenTool = 'Rake' | 'Stone' | 'Grass';

export interface GardenAction {
  tool: GardenTool;
  points: number[];
  directions: number[];
  breaks: boolean[];
  teeth: number;
  spacing: number;
  angle: number;
  strength: number;
}

export interface GardenState {
  actions: GardenAction[];
  undone: GardenAction[];
  teeth: number;
  spacing: number;
  angle: number;
  strength: number;
  direction: number;
  aiImage?: Blob;
}

export function createDefaultGardenState(): GardenState {
  return {
    actions: [],
    undone: [],
    teeth: 9,
    spacing: 5,
    angle: 0,
    strength: 5,
    direction: 0,
  };
}

function isRecord(value: unknown): value is Record<string, unknown> {
  return typeof value === 'object' && value !== null && !Array.isArray(value);
}

function integerInRange(value: unknown, min: number, max: number, key: string): number {
  if (typeof value !== 'number' || !Number.isInteger(value) || value < min || value > max) {
    throw new Error(`Invalid garden ${key}.`);
  }
  return value;
}

function numberList(value: unknown, key: string): number[] {
  if (!Array.isArray(value) || value.some((entry) => typeof entry !== 'number' || !Number.isFinite(entry))) {
    throw new Error(`Invalid garden ${key}.`);
  }
  return [...value];
}

function parseAction(value: unknown): GardenAction {
  if (!isRecord(value) || !['Rake', 'Stone', 'Grass'].includes(String(value.tool))) {
    throw new Error('Invalid garden action.');
  }
  const points = numberList(value.points, 'points');
  const directions = numberList(value.directions, 'directions');
  if (points.length < 2 || points.length % 2 !== 0 || directions.length !== points.length / 2) {
    throw new Error('Invalid garden stroke geometry.');
  }
  if (!Array.isArray(value.breaks) || value.breaks.length !== directions.length || value.breaks.some((entry) => typeof entry !== 'boolean')) {
    throw new Error('Invalid garden stroke breaks.');
  }
  return {
    tool: value.tool as GardenTool,
    points,
    directions,
    breaks: [...value.breaks] as boolean[],
    teeth: integerInRange(value.teeth, 1, 20, 'teeth'),
    spacing: integerInRange(value.spacing, 2, 15, 'spacing'),
    angle: integerInRange(value.angle, 0, 180, 'angle'),
    strength: integerInRange(value.strength, 1, 10, 'strength'),
  };
}

export function parseGardenState(value: unknown): GardenState {
  if (!isRecord(value) || !Array.isArray(value.actions) || !Array.isArray(value.undone)) {
    throw new Error('Invalid saved Zen Garden state.');
  }
  if (typeof value.direction !== 'number' || !Number.isFinite(value.direction)) {
    throw new Error('Invalid garden rake direction.');
  }
  if (value.aiImage !== undefined && (typeof Blob === 'undefined' || !(value.aiImage instanceof Blob))) {
    throw new Error('Invalid saved Zen Garden image.');
  }
  return {
    actions: value.actions.map(parseAction),
    undone: value.undone.map(parseAction),
    teeth: integerInRange(value.teeth, 1, 20, 'teeth'),
    spacing: integerInRange(value.spacing, 2, 15, 'spacing'),
    angle: integerInRange(value.angle, 0, 180, 'angle'),
    strength: integerInRange(value.strength, 1, 10, 'strength'),
    direction: value.direction,
    ...(value.aiImage instanceof Blob ? { aiImage: value.aiImage } : {}),
  };
}
