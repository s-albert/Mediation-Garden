import { useEffect, useRef, useState, type PointerEvent as ReactPointerEvent } from 'react';
import { ConfirmDialog } from '../components/ConfirmDialog';
import { Icon } from '../components/Icon';
import { downloadBlob } from '../platform/fileIo';
import { exportGardenImage, prepareGardenCanvas, renderGarden } from '../core/gardenCanvas';
import { type GardenAction, type GardenState, type GardenTool } from '../core/gardenModel';

interface GardenScreenProps {
  garden: GardenState;
  aiConfigured: boolean;
  onGenerateGardenImage: (
    sourceImage: Blob,
    prompt: string,
    onProgress: (percent: number) => void,
  ) => Promise<Blob>;
  onSaveGarden: (next: GardenState) => Promise<void>;
  onToast: (message: string) => void;
}

interface Point {
  x: number;
  y: number;
}

interface RakeOptions {
  teeth: number;
  spacing: number;
  angle: number;
  strength: number;
}

function initialAction(tool: GardenTool, garden: GardenState): GardenAction {
  return {
    tool,
    points: [],
    directions: [],
    breaks: [],
    teeth: garden.teeth,
    spacing: garden.spacing,
    angle: garden.angle,
    strength: garden.strength,
  };
}

function canCommit(action: GardenAction): boolean {
  if (action.tool === 'Rake') {
    for (let index = 1; index < action.points.length / 2; index++) {
      if (
        !action.breaks[index] &&
        (action.points[index * 2] !== action.points[index * 2 - 2] ||
          action.points[index * 2 + 1] !== action.points[index * 2 - 1])
      ) return true;
    }
    return false;
  }
  if (action.tool === 'Stone') return action.points.length >= 6;
  return action.points.length >= 4;
}

function clamp(value: number, min: number, max: number): number {
  return Math.max(min, Math.min(max, value));
}

export function GardenScreen({
  garden,
  aiConfigured,
  onGenerateGardenImage,
  onSaveGarden,
  onToast,
}: GardenScreenProps) {
  const [gardenState, setGardenState] = useState(garden);
  const gardenRef = useRef(garden);
  const [tool, setTool] = useState<GardenTool>('Rake');
  const [activeStroke, setActiveStroke] = useState<GardenAction | null>(null);
  const strokeRef = useRef<GardenAction | null>(null);
  const [rakePreview, setRakePreview] = useState<{ x: number; y: number; direction: number } | null>(null);
  const rakePreviewRef = useRef<{ x: number; y: number; direction: number } | null>(null);
  const [confirmClear, setConfirmClear] = useState(false);
  const [showAiImage, setShowAiImage] = useState(Boolean(garden.aiImage));
  const [aiImageUrl, setAiImageUrl] = useState<string | null>(null);
  const [aiPrompt, setAiPrompt] = useState('Create a realistic 3D zen garden interpretation that preserves the layout and objects.');
  const [aiProgress, setAiProgress] = useState<number | null>(null);
  const [isGeneratingAiImage, setIsGeneratingAiImage] = useState(false);
  const [rakeDraft, setRakeDraft] = useState<RakeOptions>(() => ({
    teeth: garden.teeth,
    spacing: garden.spacing,
    angle: garden.angle,
    strength: garden.strength,
  }));
  const canvasRef = useRef<HTMLCanvasElement>(null);
  const pointers = useRef(new Map<number, Point>());
  const primaryId = useRef<number | null>(null);
  const secondaryId = useRef<number | null>(null);
  const direction = useRef(garden.direction);
  const alignmentOffset = useRef<number | null>(null);
  const lift = useRef(false);

  useEffect(() => {
    if (!gardenState.aiImage) {
      setAiImageUrl(null);
      return;
    }
    const url = URL.createObjectURL(gardenState.aiImage);
    setAiImageUrl(url);
    return () => URL.revokeObjectURL(url);
  }, [gardenState.aiImage]);

  const persist = (next: GardenState) => {
    const nextWithoutAiImage = { ...next };
    delete nextWithoutAiImage.aiImage;
    gardenRef.current = nextWithoutAiImage;
    setGardenState(nextWithoutAiImage);
    setShowAiImage(false);
    void onSaveGarden(nextWithoutAiImage).catch((error: unknown) => {
      onToast(error instanceof Error ? `Could not save garden: ${error.message}` : 'Could not save garden.');
    });
  };

  useEffect(() => {
    rakePreviewRef.current = rakePreview;
  }, [rakePreview]);

  useEffect(() => {
    direction.current = gardenState.direction;
    setRakeDraft({
      teeth: gardenState.teeth,
      spacing: gardenState.spacing,
      angle: gardenState.angle,
      strength: gardenState.strength,
    });
  }, [gardenState]);

  useEffect(() => {
    const canvas = canvasRef.current;
    if (!canvas) return;
    const resize = () => {
      prepareGardenCanvas(canvas);
      try {
        renderGarden(canvas, gardenRef.current, strokeRef.current, rakePreviewRef.current);
      } catch (error) {
        onToast(error instanceof Error ? error.message : 'Could not draw the garden.');
      }
    };
    if (typeof ResizeObserver === 'undefined') {
      window.addEventListener('resize', resize);
      resize();
      return () => window.removeEventListener('resize', resize);
    }
    const observer = new ResizeObserver(resize);
    observer.observe(canvas);
    resize();
    return () => observer.disconnect();
  }, [onToast]);

  useEffect(() => {
    const canvas = canvasRef.current;
    if (!canvas) return;
    try {
      renderGarden(canvas, gardenState, activeStroke, rakePreview);
    } catch (error) {
      onToast(error instanceof Error ? error.message : 'Could not draw the garden.');
    }
  }, [gardenState, activeStroke, rakePreview, onToast]);

  const pointFromClient = (canvas: HTMLCanvasElement, clientX: number, clientY: number): Point => {
    const rect = canvas.getBoundingClientRect();
    return {
      x: clamp(((clientX - rect.left) / rect.width) * 1000, 0, 1000),
      y: clamp(((clientY - rect.top) / rect.height) * 1000, 0, 1000),
    };
  };

  const eventPoint = (event: ReactPointerEvent<HTMLCanvasElement>): Point =>
    pointFromClient(event.currentTarget, event.clientX, event.clientY);

  const addStrokePoint = (point: Point, forceBreak = false) => {
    const stroke = strokeRef.current;
    if (!stroke) return;
    const angle = direction.current;
    const isRake = stroke.tool === 'Rake';
    const rakeHandle = 168;
    const nextPoint = isRake
      ? { x: point.x + Math.sin(angle) * rakeHandle, y: point.y - Math.cos(angle) * rakeHandle }
      : point;
    const next: GardenAction = {
      ...stroke,
      points: [...stroke.points, nextPoint.x, nextPoint.y],
      directions: [...stroke.directions, angle],
      breaks: [...stroke.breaks, forceBreak || lift.current],
    };
    lift.current = false;
    strokeRef.current = next;
    setActiveStroke(next);
    if (isRake) setRakePreview({ ...nextPoint, direction: angle });
  };

  const startStroke = (event: ReactPointerEvent<HTMLCanvasElement>) => {
    if (event.pointerType === 'mouse' && event.button !== 0) return;
    if (
      primaryId.current !== null &&
      (strokeRef.current?.tool !== 'Rake' || secondaryId.current !== null)
    ) return;
    event.preventDefault();
    event.currentTarget.setPointerCapture(event.pointerId);
    const point = eventPoint(event);
    pointers.current.set(event.pointerId, point);
    if (primaryId.current === null) {
      primaryId.current = event.pointerId;
      secondaryId.current = null;
      alignmentOffset.current = null;
      lift.current = false;
      const stroke = initialAction(tool, gardenRef.current);
      strokeRef.current = stroke;
      setActiveStroke(stroke);
      direction.current = gardenRef.current.direction;
      addStrokePoint(point, true);
      return;
    }
    if (strokeRef.current?.tool === 'Rake' && secondaryId.current === null) {
      secondaryId.current = event.pointerId;
      const first = pointers.current.get(primaryId.current);
      if (first) {
        const angle = Math.atan2(point.y - first.y, point.x - first.x);
        alignmentOffset.current = direction.current - angle;
      }
    }
  };

  const moveStroke = (event: ReactPointerEvent<HTMLCanvasElement>) => {
    if (!pointers.current.has(event.pointerId)) return;
    event.preventDefault();
    const coalesced = event.nativeEvent.getCoalescedEvents?.() ?? [];
    const samples = coalesced.length > 0 ? coalesced : [event.nativeEvent];
    for (const sample of samples) {
      const point = pointFromClient(event.currentTarget, sample.clientX, sample.clientY);
      pointers.current.set(event.pointerId, point);
      const first = primaryId.current === null ? undefined : pointers.current.get(primaryId.current);
      const second = secondaryId.current === null ? undefined : pointers.current.get(secondaryId.current);
      if (first && second && strokeRef.current?.tool === 'Rake') {
        const fingerAngle = Math.atan2(second.y - first.y, second.x - first.x);
        if (alignmentOffset.current === null) {
          alignmentOffset.current = direction.current - fingerAngle;
        }
        direction.current = fingerAngle + alignmentOffset.current;
        lift.current = true;
        setRakePreview({
          x: first.x + Math.sin(direction.current) * 168,
          y: first.y - Math.cos(direction.current) * 168,
          direction: direction.current,
        });
      } else if (event.pointerId === primaryId.current) {
        addStrokePoint(point);
      }
    }
  };

  const endStroke = (event: ReactPointerEvent<HTMLCanvasElement>) => {
    if (!pointers.current.has(event.pointerId)) return;
    event.preventDefault();
    const point = eventPoint(event);
    pointers.current.set(event.pointerId, point);

    if (event.pointerId === secondaryId.current) {
      pointers.current.delete(event.pointerId);
      secondaryId.current = null;
      alignmentOffset.current = null;
      lift.current = true;
      return;
    }

    if (event.pointerId === primaryId.current && secondaryId.current !== null) {
      pointers.current.delete(event.pointerId);
      primaryId.current = secondaryId.current;
      secondaryId.current = null;
      alignmentOffset.current = null;
      lift.current = true;
      return;
    }

    if (event.pointerId !== primaryId.current) return;
    addStrokePoint(point);
    const completed = strokeRef.current;
    pointers.current.clear();
    primaryId.current = null;
    secondaryId.current = null;
    alignmentOffset.current = null;
    lift.current = false;
    strokeRef.current = null;
    setActiveStroke(null);
    setRakePreview(null);
    const nextDirection = direction.current;
    if (completed && canCommit(completed)) {
      persist({
        ...gardenRef.current,
        actions: [...gardenRef.current.actions, completed],
        undone: [],
        direction: nextDirection,
      });
    } else if (gardenRef.current.direction !== nextDirection) {
      persist({ ...gardenRef.current, direction: nextDirection });
    }
  };

  const cancelStroke = (event: ReactPointerEvent<HTMLCanvasElement>) => {
    if (!pointers.current.has(event.pointerId)) return;
    pointers.current.clear();
    primaryId.current = null;
    secondaryId.current = null;
    alignmentOffset.current = null;
    lift.current = false;
    strokeRef.current = null;
    setActiveStroke(null);
    setRakePreview(null);
  };

  const changeRakeOption = (key: keyof RakeOptions, value: number) => {
    setRakeDraft((current) => ({ ...current, [key]: value }));
  };

  const applyRakeOptions = () => {
    const next = {
      ...gardenRef.current,
      ...rakeDraft,
      direction: (rakeDraft.angle * Math.PI) / 180,
    };
    direction.current = next.direction;
    persist(next);
    onToast('Rake options saved.');
  };

  const undo = () => {
    if (gardenState.actions.length === 0) return;
    persist({
      ...gardenState,
      actions: gardenState.actions.slice(0, -1),
      undone: [...gardenState.undone, gardenState.actions[gardenState.actions.length - 1]],
    });
  };

  const redo = () => {
    if (gardenState.undone.length === 0) return;
    persist({
      ...gardenState,
      actions: [...gardenState.actions, gardenState.undone[gardenState.undone.length - 1]],
      undone: gardenState.undone.slice(0, -1),
    });
  };

  const clearGarden = () => {
    direction.current = (gardenState.angle * Math.PI) / 180;
    persist({ ...gardenState, actions: [], undone: [], direction: direction.current });
    setConfirmClear(false);
  };

  const exportImage = async (type: 'image/png' | 'image/jpeg') => {
    try {
      const blob = await exportGardenImage(gardenState, type);
      downloadBlob(type === 'image/png' ? 'zen-garden.png' : 'zen-garden.jpg', blob);
      onToast(`Garden exported as ${type === 'image/png' ? 'PNG' : 'JPG'}.`);
    } catch (error) {
      onToast(error instanceof Error ? `Could not export garden: ${error.message}` : 'Could not export garden.');
    }
  };

  const generateAiImage = async (refine = false) => {
    if (!aiConfigured) {
      onToast('Configure an AI provider and API key in Settings first.');
      return;
    }
    if (!aiPrompt.trim()) {
      onToast('Enter a prompt for the garden image.');
      return;
    }
    setIsGeneratingAiImage(true);
    setAiProgress(0);
    try {
      const sourceImage = refine && gardenState.aiImage
        ? gardenState.aiImage
        : await exportGardenImage(gardenState, 'image/png');
      const image = await onGenerateGardenImage(sourceImage, aiPrompt.trim(), setAiProgress);
      const next = { ...gardenRef.current, aiImage: image };
      await onSaveGarden(next);
      gardenRef.current = next;
      setGardenState(next);
      setShowAiImage(true);
      onToast(refine ? '3D garden image refined.' : '3D garden image generated.');
    } catch (error) {
      onToast(error instanceof Error ? error.message : 'Could not generate the 3D garden image.');
    } finally {
      setIsGeneratingAiImage(false);
      setAiProgress(null);
    }
  };

  const removeAiImage = async () => {
    const next = { ...gardenRef.current };
    delete next.aiImage;
    try {
      await onSaveGarden(next);
      gardenRef.current = next;
      setGardenState(next);
      setShowAiImage(false);
      onToast('3D garden image removed.');
    } catch (error) {
      onToast(error instanceof Error ? `Could not remove image: ${error.message}` : 'Could not remove image.');
    }
  };

  const exportAiImage = () => {
    if (!gardenState.aiImage) return;
    const extension = gardenState.aiImage.type === 'image/jpeg' ? 'jpg' : 'png';
    downloadBlob(`zen-garden-3d.${extension}`, gardenState.aiImage);
    onToast('3D garden image exported.');
  };

  return (
    <div className="screen-stack">
      <p className="note-text">
        Drag slowly to rake, outline a stone, or plant grass. While raking, use two fingers to align the rake.
        Your garden saves automatically on this device.
      </p>

      <section className="card screen-stack">
        <div className="field">
          <label htmlFor="garden-tool">Garden object</label>
          <select
            id="garden-tool"
            className="select"
            value={tool}
            onChange={(event) => setTool(event.target.value as GardenTool)}
          >
            <option value="Rake">Rake</option>
            <option value="Stone">Stone</option>
            <option value="Grass">Grass</option>
          </select>
        </div>
        <div className="btn-row">
          <button type="button" className="btn" disabled={!gardenState.actions.length} onClick={undo}>
            <Icon name="undo" size={18} /><span>Undo</span>
          </button>
          <button type="button" className="btn" disabled={!gardenState.undone.length} onClick={redo}>
            <Icon name="redo" size={18} /><span>Redo</span>
          </button>
          <button
            type="button"
            className="btn"
            disabled={!gardenState.actions.length && !gardenState.undone.length}
            onClick={() => setConfirmClear(true)}
          >
            <Icon name="add" size={18} /><span>New</span>
          </button>
        </div>

        <details>
          <summary className="field-label">Rake options</summary>
          <div className="screen-stack garden-options">
            <label className="field">Teeth ({rakeDraft.teeth})
              <input className="range-input" type="range" min={1} max={20} value={rakeDraft.teeth} onChange={(event) => changeRakeOption('teeth', Number(event.target.value))} />
            </label>
            <label className="field">Tooth spacing ({rakeDraft.spacing})
              <input className="range-input" type="range" min={2} max={15} value={rakeDraft.spacing} onChange={(event) => changeRakeOption('spacing', Number(event.target.value))} />
            </label>
            <label className="field">Rake angle ({rakeDraft.angle}°)
              <input className="range-input" type="range" min={0} max={180} value={rakeDraft.angle} onChange={(event) => changeRakeOption('angle', Number(event.target.value))} />
            </label>
            <label className="field">Strength ({rakeDraft.strength})
              <input className="range-input" type="range" min={1} max={10} value={rakeDraft.strength} onChange={(event) => changeRakeOption('strength', Number(event.target.value))} />
            </label>
            <button type="button" className="btn btn-primary" onClick={applyRakeOptions}>Apply rake options</button>
          </div>
        </details>
      </section>

      {showAiImage && aiImageUrl ? (
        <section className="card screen-stack">
          <h2 className="card-title">3D Garden Preview</h2>
          <img className="garden-ai-image" src={aiImageUrl} alt="AI-generated 3D interpretation of your Zen Garden" />
          <div className="btn-row">
            <button type="button" className="btn" onClick={() => setShowAiImage(false)}>Back to 2D canvas</button>
            <button type="button" className="btn" onClick={exportAiImage}>Export 3D image</button>
          </div>
        </section>
      ) : (
        <canvas
          ref={canvasRef}
          className="garden-canvas"
          role="img"
          aria-label="Zen Garden drawing canvas. Drag to draw with the selected tool."
          onPointerDown={startStroke}
          onPointerMove={moveStroke}
          onPointerUp={endStroke}
          onPointerCancel={cancelStroke}
          onLostPointerCapture={cancelStroke}
        />
      )}

      <section className="card screen-stack">
        <h2 className="card-title">3D Garden Image (optional AI)</h2>
        <p className="card-subtitle">
          Sends your 2D garden image and prompt to the selected provider. Review the network and API-key
          disclosure in Settings before generating; provider charges may apply.
        </p>
        <div className="field">
          <label htmlFor="garden-ai-prompt">Image prompt</label>
          <textarea
            id="garden-ai-prompt"
            className="textarea"
            rows={3}
            value={aiPrompt}
            onChange={(event) => setAiPrompt(event.target.value)}
          />
        </div>
        <div className="btn-row">
          <button
            type="button"
            className="btn btn-primary"
            disabled={!aiConfigured || isGeneratingAiImage}
            aria-busy={isGeneratingAiImage}
            onClick={() => void generateAiImage(Boolean(gardenState.aiImage))}
          >
            {isGeneratingAiImage
              ? `Generating${aiProgress === null ? '…' : ` (${aiProgress}%)`}`
              : gardenState.aiImage ? 'Refine 3D image' : 'Generate 3D image'}
          </button>
          {gardenState.aiImage && (
            <>
              <button type="button" className="btn" disabled={isGeneratingAiImage} onClick={() => setShowAiImage(true)}>
                View 3D image
              </button>
              <button type="button" className="btn btn-danger" disabled={isGeneratingAiImage} onClick={() => void removeAiImage()}>
                Remove 3D image
              </button>
            </>
          )}
        </div>
        {!aiConfigured && <p className="note-text">Configure an AI provider and key in Settings to use this optional feature.</p>}
      </section>

      <section className="card screen-stack">
        <h2 className="card-title">Export garden</h2>
        <div className="btn-row">
          <button type="button" className="btn" onClick={() => void exportImage('image/png')}>
            <Icon name="export" size={18} /><span>Export PNG</span>
          </button>
          <button type="button" className="btn" onClick={() => void exportImage('image/jpeg')}>
            <Icon name="export" size={18} /><span>Export JPG</span>
          </button>
        </div>
      </section>

      {confirmClear && (
        <ConfirmDialog
          title="Start with a new Zen Garden?"
          message="This removes the stones and grass and smooths the sand to an even surface."
          cancelLabel="Cancel"
          confirmLabel="Clear"
          danger
          onCancel={() => setConfirmClear(false)}
          onConfirm={clearGarden}
        />
      )}
    </div>
  );
}
