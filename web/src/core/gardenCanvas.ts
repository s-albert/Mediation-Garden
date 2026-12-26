import { type GardenAction, type GardenState } from './gardenModel';

const CANVAS_SIZE = 1000;
const RAKE_HALF_WIDTH = 42;
let sandLayer: HTMLCanvasElement | null = null;
let rakeLayer: HTMLCanvasElement | null = null;

function createSandLayer(): HTMLCanvasElement {
  const layer = document.createElement('canvas');
  layer.width = CANVAS_SIZE;
  layer.height = CANVAS_SIZE;
  const context = layer.getContext('2d');
  if (!context) throw new Error('Canvas rendering is unavailable.');
  context.fillStyle = '#c5c5c5';
  context.fillRect(0, 0, CANVAS_SIZE, CANVAS_SIZE);
  let seed = 41;
  const random = () => {
    seed = (seed * 1664525 + 1013904223) >>> 0;
    return seed / 0x1_0000_0000;
  };
  context.fillStyle = 'rgba(75, 75, 75, 0.16)';
  for (let i = 0; i < 6000; i++) {
    context.beginPath();
    context.arc(random() * CANVAS_SIZE, random() * CANVAS_SIZE, 0.7, 0, Math.PI * 2);
    context.fill();
  }
  return layer;
}

function makePath(action: GardenAction, context: CanvasRenderingContext2D): void {
  context.beginPath();
  for (let i = 0; i < action.points.length; i += 2) {
    const x = action.points[i];
    const y = action.points[i + 1];
    if (i === 0 || action.breaks[i / 2]) context.moveTo(x, y);
    else context.lineTo(x, y);
  }
}

function makeRakeToothPath(
  action: GardenAction,
  context: CanvasRenderingContext2D,
  offset: number,
): void {
  context.beginPath();
  for (let i = 0; i < action.points.length; i += 2) {
    const angle = action.directions[i / 2];
    const x = action.points[i] + Math.cos(angle) * offset;
    const y = action.points[i + 1] + Math.sin(angle) * offset;
    if (i === 0 || action.breaks[i / 2]) context.moveTo(x, y);
    else context.lineTo(x, y);
  }
}

function drawRake(context: CanvasRenderingContext2D, action: GardenAction): void {
  const halfWidth = (action.teeth - 1) * action.spacing;
  context.save();
  context.globalCompositeOperation = 'destination-out';
  context.fillStyle = '#000';
  for (let i = 2; i < action.points.length; i += 2) {
    if (action.breaks[i / 2]) continue;
    const previousAngle = action.directions[i / 2 - 1];
    const nextAngle = action.directions[i / 2];
    const dx0 = Math.cos(previousAngle) * halfWidth;
    const dy0 = Math.sin(previousAngle) * halfWidth;
    const dx1 = Math.cos(nextAngle) * halfWidth;
    const dy1 = Math.sin(nextAngle) * halfWidth;
    context.beginPath();
    context.moveTo(action.points[i - 2] - dx0, action.points[i - 1] - dy0);
    context.lineTo(action.points[i - 2] + dx0, action.points[i - 1] + dy0);
    context.lineTo(action.points[i] + dx1, action.points[i + 1] + dy1);
    context.lineTo(action.points[i] - dx1, action.points[i + 1] - dy1);
    context.closePath();
    context.fill();
  }
  context.restore();

  const shade = 193 - 12 * action.strength;
  for (let tooth = 0; tooth < action.teeth; tooth++) {
    const offset = (tooth - (action.teeth - 1) / 2) * action.spacing * 2;
    context.lineWidth = 2;
    context.lineCap = 'round';
    context.lineJoin = 'round';
    context.strokeStyle = `rgba(${shade}, ${shade}, ${shade}, 0.32)`;
    makeRakeToothPath(action, context, offset);
    context.stroke();
    context.save();
    context.translate(2, 2);
    context.strokeStyle = '#e4e4e4';
    context.globalAlpha = 0.42;
    makeRakeToothPath(action, context, offset);
    context.stroke();
    context.restore();
  }
}

function hashPoints(points: readonly number[]): number {
  let hash = 0;
  for (const point of points) hash = (Math.imul(hash, 31) + Math.trunc(point)) | 0;
  return hash >>> 0;
}

function drawStone(context: CanvasRenderingContext2D, action: GardenAction): void {
  let left = Infinity;
  let right = -Infinity;
  let top = Infinity;
  let bottom = -Infinity;
  for (let i = 0; i < action.points.length; i += 2) {
    left = Math.min(left, action.points[i]);
    right = Math.max(right, action.points[i]);
    top = Math.min(top, action.points[i + 1]);
    bottom = Math.max(bottom, action.points[i + 1]);
  }
  if (right - left < 1 || bottom - top < 1) return;
  makePath(action, context);
  context.closePath();
  const gradient = context.createLinearGradient(left, top, right, bottom);
  gradient.addColorStop(0, '#988f9d');
  gradient.addColorStop(1, '#c5bdc8');
  context.fillStyle = gradient;
  context.fill();
  context.lineWidth = 3;
  context.strokeStyle = '#55515a';
  context.stroke();
}

function drawGrass(context: CanvasRenderingContext2D, action: GardenAction): void {
  if (action.points.length < 4) return;
  const x = action.points[0];
  const y = action.points[1];
  const last = action.points.length - 2;
  const radius = Math.max(12, Math.min(150, Math.hypot(action.points[last] - x, action.points[last + 1] - y)));
  let seed = hashPoints(action.points);
  const random = () => {
    seed = (Math.imul(seed, 1664525) + 1013904223) >>> 0;
    return seed / 0x1_0000_0000;
  };
  context.lineWidth = 2;
  for (let blade = 0; blade < 100; blade++) {
    const grassX = x + (random() - 0.5) * radius * 2;
    const grassY = y + (random() - 0.5) * radius;
    context.beginPath();
    context.moveTo(grassX, grassY);
    context.lineTo(grassX + (random() - 0.5) * 20, grassY - 10 - random() * 35);
    context.strokeStyle = blade % 2 === 0 ? '#526a3d' : '#819553';
    context.stroke();
  }
}

function drawDecorations(context: CanvasRenderingContext2D, actions: readonly GardenAction[]): void {
  for (const action of actions) if (action.tool === 'Stone') drawStone(context, action);
  for (const action of actions) if (action.tool === 'Grass') drawGrass(context, action);
}

export function renderGarden(
  canvas: HTMLCanvasElement,
  state: GardenState,
  active?: GardenAction | null,
  rakePreview?: { x: number; y: number; direction: number } | null,
): void {
  const context = canvas.getContext('2d');
  if (!context) throw new Error('Canvas rendering is unavailable.');
  if (!sandLayer) sandLayer = createSandLayer();

  context.setTransform(canvas.width / CANVAS_SIZE, 0, 0, canvas.height / CANVAS_SIZE, 0, 0);
  context.clearRect(0, 0, CANVAS_SIZE, CANVAS_SIZE);
  context.drawImage(sandLayer, 0, 0);

  if (!rakeLayer) {
    rakeLayer = document.createElement('canvas');
    rakeLayer.width = CANVAS_SIZE;
    rakeLayer.height = CANVAS_SIZE;
  }
  const rakeContext = rakeLayer.getContext('2d');
  if (!rakeContext) throw new Error('Canvas rendering is unavailable.');
  rakeContext.clearRect(0, 0, CANVAS_SIZE, CANVAS_SIZE);
  for (const action of state.actions) if (action.tool === 'Rake') drawRake(rakeContext, action);
  if (active?.tool === 'Rake') drawRake(rakeContext, active);
  context.drawImage(rakeLayer, 0, 0);

  const decorations = state.actions.filter((action) => action.tool !== 'Rake');
  if (active && active.tool !== 'Rake') decorations.push(active);
  drawDecorations(context, decorations);

  if (active?.tool === 'Rake' && rakePreview) {
    const dx = Math.cos(rakePreview.direction);
    const dy = Math.sin(rakePreview.direction);
    const halfBar = RAKE_HALF_WIDTH;
    const barX = dx * halfBar;
    const barY = dy * halfBar;
    context.beginPath();
    context.moveTo(rakePreview.x, rakePreview.y);
    context.lineTo(rakePreview.x - dy * halfBar * 4, rakePreview.y + dx * halfBar * 4);
    context.strokeStyle = '#79502e';
    context.lineWidth = 5;
    context.lineCap = 'round';
    context.stroke();
    context.beginPath();
    context.moveTo(rakePreview.x - barX, rakePreview.y - barY);
    context.lineTo(rakePreview.x + barX, rakePreview.y + barY);
    context.stroke();
  }
}

export function prepareGardenCanvas(canvas: HTMLCanvasElement): void {
  const bounds = canvas.getBoundingClientRect();
  if (bounds.width <= 0 || bounds.height <= 0) return;
  const pixelRatio = Math.max(1, window.devicePixelRatio || 1);
  const width = Math.round(bounds.width * pixelRatio);
  const height = Math.round(bounds.height * pixelRatio);
  if (canvas.width !== width || canvas.height !== height) {
    canvas.width = width;
    canvas.height = height;
  }
}

export async function exportGardenImage(state: GardenState, mimeType: 'image/png' | 'image/jpeg'): Promise<Blob> {
  const canvas = document.createElement('canvas');
  canvas.width = CANVAS_SIZE;
  canvas.height = CANVAS_SIZE;
  renderGarden(canvas, state);
  const blob = await new Promise<Blob | null>((resolve) => canvas.toBlob(resolve, mimeType, 0.92));
  if (!blob) throw new Error('The browser could not export the garden image.');
  return blob;
}
