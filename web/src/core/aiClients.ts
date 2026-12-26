import { type AiProvider } from './aiSettings';

export interface AiClientConfiguration {
  provider: AiProvider;
  apiKey: string;
  baseUrl: string;
}

export class AiClientError extends Error {
  readonly fatal: boolean;

  constructor(message: string, fatal = false) {
    super(message);
    this.name = 'AiClientError';
    this.fatal = fatal;
  }
}

const OPENAI_TEXT_MODELS = ['gpt-4o-mini', 'gpt-4o', 'gpt-3.5-turbo'];
const OPENAI_FALLBACK_IMAGE_MODEL = 'dall-e-2';
const GEMINI_TEXT_MODELS = ['gemini-2.0-flash', 'gemini-1.5-flash', 'gemini-1.5-pro'];
const GEMINI_IMAGE_MODELS = [
  'imagen-3.0-generate-002',
  'imagen-3.0-fast-generate-001',
  'gemini-2.0-flash',
];
const TEXT_TIMEOUT_MS = 30_000;
const IMAGE_TIMEOUT_MS = 180_000;

function isRecord(value: unknown): value is Record<string, unknown> {
  return typeof value === 'object' && value !== null && !Array.isArray(value);
}

export function cleanAndValidateAiKey(rawKey: string): string {
  let key = rawKey.replace(/[\uFEFF\u200B\u200C\u200D]/g, '').trim();
  if ((key.startsWith('"') && key.endsWith('"')) || (key.startsWith("'") && key.endsWith("'"))) {
    key = key.slice(1, -1).trim();
  }
  if (!key) throw new Error('API key cannot be empty.');
  if (key.length > 4096) throw new Error('API key exceeds maximum allowed length.');
  if (/\s/.test(key)) throw new Error('API key cannot contain spaces or whitespace.');
  if ([...key].some((character) => character.charCodeAt(0) < 0x21 || character.charCodeAt(0) > 0x7e)) {
    throw new Error('API key contains invalid characters.');
  }
  return key;
}

export function normalizeAiBaseUrl(provider: AiProvider, rawUrl: string): string {
  let url: URL;
  try {
    url = new URL(rawUrl.trim());
  } catch {
    throw new Error('Enter a valid HTTPS API base URL.');
  }
  const localHttp =
    url.protocol === 'http:' && ['localhost', '127.0.0.1', '[::1]'].includes(url.hostname);
  if (url.protocol !== 'https:' && !localHttp) {
    throw new Error('API base URLs must use HTTPS (HTTP is allowed only for localhost).');
  }
  if (url.username || url.password || url.search || url.hash) {
    throw new Error('API base URL cannot include credentials, query parameters, or a fragment.');
  }
  const path = url.pathname.replace(/\/+$/, '');
  if (path.includes('..')) throw new Error('API base URL contains an invalid path.');
  if (provider === 'gemini' && !path) {
    throw new Error('Gemini API base URL must include its version path, such as /v1beta.');
  }
  return `${url.origin}${path}`;
}

function baseUrl(configuration: AiClientConfiguration): string {
  const normalized = normalizeAiBaseUrl(configuration.provider, configuration.baseUrl);
  return normalized;
}

function apiKey(configuration: AiClientConfiguration): string {
  return cleanAndValidateAiKey(configuration.apiKey);
}

async function request(
  provider: AiProvider,
  url: string,
  init: RequestInit,
  timeoutMs: number,
): Promise<Response> {
  const controller = new AbortController();
  const timeout = setTimeout(() => controller.abort(), timeoutMs);
  try {
    return await fetch(url, { ...init, signal: controller.signal });
  } catch (error) {
    if (controller.signal.aborted) {
      throw new AiClientError(`${providerName(provider)} request timed out. Try again later.`);
    }
    const detail = error instanceof Error ? ` ${error.message}` : '';
    throw new AiClientError(
      `${providerName(provider)} request could not reach the service. Check your connection and browser CORS access.${detail} If CORS is blocked, configure an HTTPS CORS-enabled proxy in Settings.`,
    );
  } finally {
    clearTimeout(timeout);
  }
}

function providerName(provider: AiProvider): string {
  return provider === 'openai' ? 'OpenAI' : 'Gemini';
}

async function readJson(response: Response, provider: AiProvider): Promise<unknown> {
  const text = await response.text();
  let body: unknown;
  try {
    body = text ? JSON.parse(text) : {};
  } catch {
    body = null;
  }
  if (!response.ok) {
    const detail = provider === 'openai' ? parseOpenAiError(body) : parseGeminiError(body);
    const message = detail || `${providerName(provider)} API error (HTTP ${response.status}).`;
    const fatal =
      response.status === 401 ||
      response.status === 403 ||
      response.status === 429 ||
      (provider === 'openai' && response.status === 400 && /quota|key|billing/i.test(message));
    throw new AiClientError(message, fatal);
  }
  if (body === null) throw new AiClientError(`${providerName(provider)} returned invalid JSON.`);
  return body;
}

function parseOpenAiError(body: unknown): string | null {
  if (!isRecord(body) || !isRecord(body.error)) return null;
  return typeof body.error.message === 'string' && body.error.message.trim()
    ? body.error.message.trim()
    : null;
}

function parseGeminiError(body: unknown): string | null {
  if (!isRecord(body) || !isRecord(body.error)) return null;
  return typeof body.error.message === 'string' && body.error.message.trim()
    ? body.error.message.trim()
    : null;
}

export function parseOpenAiChatResponse(body: unknown): string | null {
  if (!isRecord(body) || !Array.isArray(body.choices)) return null;
  const first = body.choices[0];
  if (!isRecord(first) || !isRecord(first.message)) return null;
  return typeof first.message.content === 'string' && first.message.content.trim()
    ? first.message.content.trim()
    : null;
}

export function parseGeminiTextResponse(body: unknown): string | null {
  if (!isRecord(body) || !Array.isArray(body.candidates)) return null;
  const first = body.candidates[0];
  if (!isRecord(first) || !isRecord(first.content) || !Array.isArray(first.content.parts)) return null;
  const text = first.content.parts
    .filter((part): part is Record<string, unknown> => isRecord(part) && typeof part.text === 'string')
    .map((part) => part.text as string)
    .join('');
  return text.trim() || null;
}

export function scoreGeminiModel(name: string, imageRequest: boolean): number {
  const lower = name.toLowerCase();
  let score = 0;
  if (imageRequest) {
    if (lower.includes('imagen')) score += 100;
    if (lower.includes('2.0')) score += 40;
    if (lower.includes('1.5')) score += 30;
    if (lower.includes('flash')) score += 20;
    if (lower.includes('fast')) score += 10;
    if (lower.includes('lite')) score -= 30;
    if (lower.includes('preview')) score -= 30;
    if (lower.includes('exp')) score -= 40;
  } else {
    if (lower.includes('imagen')) return -500;
    if (lower.includes('2.0')) score += 50;
    if (lower.includes('1.5')) score += 40;
    if (lower.includes('flash')) score += 20;
    if (lower.includes('pro')) score += 10;
    if (lower.includes('lite')) score -= 30;
    if (lower.includes('preview')) score -= 30;
    if (lower.includes('exp')) score -= 40;
  }
  return score;
}

async function discoverGeminiModels(
  configuration: AiClientConfiguration,
  imageRequest: boolean,
): Promise<string[]> {
  const fallback = imageRequest ? GEMINI_IMAGE_MODELS : GEMINI_TEXT_MODELS;
  try {
    const response = await request(
      'gemini',
      `${baseUrl(configuration)}/models`,
      { headers: { 'x-goog-api-key': apiKey(configuration) } },
      TEXT_TIMEOUT_MS,
    );
    const body = await readJson(response, 'gemini');
    if (!isRecord(body) || !Array.isArray(body.models)) return fallback;
    const supported = body.models.flatMap((model) => {
      if (!isRecord(model) || typeof model.name !== 'string' || !Array.isArray(model.supportedGenerationMethods)) return [];
      if (!model.supportedGenerationMethods.some((method) => method === 'generateContent' || method === 'predict')) return [];
      const name = model.name.replace(/^models\//, '');
      const lower = name.toLowerCase();
      const compatible = imageRequest
        ? lower.includes('imagen') || lower.includes('gemini-2') || lower.includes('gemini-1.5')
        : lower.includes('gemini') && !lower.includes('imagen');
      return compatible ? [name] : [];
    });
    supported.sort((a, b) => scoreGeminiModel(b, imageRequest) - scoreGeminiModel(a, imageRequest));
    return supported.length ? supported.slice(0, 4) : fallback;
  } catch {
    return fallback;
  }
}

async function discoverOpenAiImageModel(configuration: AiClientConfiguration): Promise<string | null> {
  try {
    const response = await request(
      'openai',
      `${baseUrl(configuration)}/models`,
      { headers: { Authorization: `Bearer ${apiKey(configuration)}` } },
      TEXT_TIMEOUT_MS,
    );
    const body = await readJson(response, 'openai');
    if (!isRecord(body) || !Array.isArray(body.data)) return null;
    return body.data
      .map((item) => (isRecord(item) && typeof item.id === 'string' ? item.id : ''))
      .find((id) => id.toLowerCase().includes('image')) ?? null;
  } catch {
    return null;
  }
}

export async function modifyChantText(
  configuration: AiClientConfiguration,
  currentText: string,
  userPrompt: string,
): Promise<string> {
  const prompt = userPrompt.trim();
  if (!prompt) throw new Error('Enter an AI prompt first.');
  const key = apiKey(configuration);
  if (configuration.provider === 'openai') {
    let lastError: AiClientError | null = null;
    for (const model of OPENAI_TEXT_MODELS) {
      try {
        const response = await request(
          'openai',
          `${baseUrl(configuration)}/chat/completions`,
          {
            method: 'POST',
            headers: { Authorization: `Bearer ${key}`, 'Content-Type': 'application/json' },
            body: JSON.stringify({
              model,
              messages: [
                {
                  role: 'system',
                  content: 'You are an assistant for meditation and mindfulness chants. Modify the provided chant text following the instruction. Return ONLY the modified chant text, without conversational filler or Markdown code fences.',
                },
                {
                  role: 'user',
                  content: `Instruction: ${prompt}${currentText.trim() ? `\n\nOriginal Chant Text:\n${currentText}` : ''}`,
                },
              ],
            }),
          },
          TEXT_TIMEOUT_MS,
        );
        const result = parseOpenAiChatResponse(await readJson(response, 'openai'));
        if (result) return result;
        lastError = new AiClientError('OpenAI returned no text content.');
      } catch (error) {
        if (!(error instanceof AiClientError)) throw error;
        lastError = error;
        if (error.fatal) break;
      }
    }
    throw lastError ?? new AiClientError('Failed to generate text with OpenAI.');
  }

  const fullPrompt = `You are an assistant for meditation and mindfulness chants. Modify the provided chant text following the instruction. Return ONLY the modified chant text, without conversational filler or Markdown code fences.\n\nInstruction: ${prompt}${currentText.trim() ? `\n\nOriginal Chant Text:\n${currentText}` : ''}`;
  const models = await discoverGeminiModels(configuration, false);
  let lastError: AiClientError | null = null;
  for (const model of models) {
    try {
      const response = await request(
        'gemini',
        `${baseUrl(configuration)}/models/${encodeURIComponent(model)}:generateContent`,
        {
          method: 'POST',
          headers: { 'Content-Type': 'application/json', 'x-goog-api-key': key },
          body: JSON.stringify({ contents: [{ parts: [{ text: fullPrompt }] }] }),
        },
        TEXT_TIMEOUT_MS,
      );
      const result = parseGeminiTextResponse(await readJson(response, 'gemini'));
      if (result) return result;
      lastError = new AiClientError('Gemini returned no text content.');
    } catch (error) {
      if (!(error instanceof AiClientError)) throw error;
      lastError = error;
      if (error.fatal) break;
    }
  }
  throw lastError ?? new AiClientError('Failed to generate text with Gemini.');
}

async function blobToBase64(blob: Blob): Promise<string> {
  const bytes = new Uint8Array(await blob.arrayBuffer());
  let binary = '';
  const chunkSize = 0x8000;
  for (let offset = 0; offset < bytes.length; offset += chunkSize) {
    binary += String.fromCharCode(...bytes.subarray(offset, offset + chunkSize));
  }
  return btoa(binary);
}

function base64ToBlob(value: string, type = 'image/png'): Blob {
  const binary = atob(value);
  const bytes = new Uint8Array(binary.length);
  for (let i = 0; i < binary.length; i++) bytes[i] = binary.charCodeAt(i);
  return new Blob([bytes], { type });
}

function parseGeminiImageResponse(body: unknown): Blob | null {
  if (!isRecord(body)) return null;
  const candidates = Array.isArray(body.candidates) ? body.candidates : [];
  for (const candidate of candidates) {
    if (!isRecord(candidate) || !isRecord(candidate.content) || !Array.isArray(candidate.content.parts)) continue;
    for (const part of candidate.content.parts) {
      if (!isRecord(part) || !isRecord(part.inlineData) || typeof part.inlineData.data !== 'string') continue;
      return base64ToBlob(
        part.inlineData.data,
        typeof part.inlineData.mimeType === 'string' ? part.inlineData.mimeType : 'image/png',
      );
    }
  }
  const predictions = Array.isArray(body.predictions) ? body.predictions : [];
  for (const prediction of predictions) {
    if (isRecord(prediction) && typeof prediction.bytesBase64Encoded === 'string') {
      return base64ToBlob(prediction.bytesBase64Encoded, 'image/png');
    }
  }
  return null;
}

async function generateGeminiGardenImage(
  configuration: AiClientConfiguration,
  sourceImage: Blob,
  prompt: string,
): Promise<Blob> {
  const key = apiKey(configuration);
  const imageBase64 = await blobToBase64(sourceImage);
  const models = await discoverGeminiModels(configuration, true);
  let lastError: AiClientError | null = null;
  for (const model of models) {
    const isImagen = model.toLowerCase().startsWith('imagen');
    const attempts = isImagen ? [false] : [true, false];
    for (const useConfig of attempts) {
      try {
        const body = isImagen
          ? {
              instances: [{ prompt, image: { bytesBase64Encoded: imageBase64 } }],
              parameters: { sampleCount: 1 },
            }
          : {
              contents: [{ parts: [{ text: prompt }, { inlineData: { mimeType: 'image/png', data: imageBase64 } }] }],
              ...(useConfig ? { generationConfig: { responseModalities: ['IMAGE', 'TEXT'] } } : {}),
            };
        const endpoint = isImagen ? 'predict' : 'generateContent';
        const response = await request(
          'gemini',
          `${baseUrl(configuration)}/models/${encodeURIComponent(model)}:${endpoint}`,
          {
            method: 'POST',
            headers: { 'Content-Type': 'application/json', 'x-goog-api-key': key },
            body: JSON.stringify(body),
          },
          IMAGE_TIMEOUT_MS,
        );
        const result = parseGeminiImageResponse(await readJson(response, 'gemini'));
        if (result) return result;
        lastError = new AiClientError(`Model ${model} returned text instead of an image.`);
      } catch (error) {
        if (!(error instanceof AiClientError)) throw error;
        lastError = error;
        if (error.fatal || /HTTP 404/.test(error.message)) break;
      }
    }
    if (lastError?.fatal) break;
  }
  throw lastError ?? new AiClientError('Failed to generate a 3D Zen Garden image with Gemini.');
}

async function generateOpenAiGardenImage(
  configuration: AiClientConfiguration,
  sourceImage: Blob,
  prompt: string,
): Promise<Blob> {
  const key = apiKey(configuration);
  const discovered = await discoverOpenAiImageModel(configuration);
  const models = [...new Set([discovered, OPENAI_FALLBACK_IMAGE_MODEL].filter((model): model is string => !!model))];
  let lastError: AiClientError | null = null;
  for (const model of models) {
    for (const includeFormat of [true, false]) {
      const form = new FormData();
      form.append('model', model);
      form.append('prompt', prompt);
      form.append('n', '1');
      form.append('size', '1024x1024');
      if (includeFormat) form.append('response_format', 'b64_json');
      form.append('image', sourceImage, 'zen-garden-canvas.png');
      try {
        const response = await request(
          'openai',
          `${baseUrl(configuration)}/images/edits`,
          { method: 'POST', headers: { Authorization: `Bearer ${key}` }, body: form },
          IMAGE_TIMEOUT_MS,
        );
        const body = await readJson(response, 'openai');
        if (!isRecord(body) || !Array.isArray(body.data) || !isRecord(body.data[0])) {
          throw new AiClientError('OpenAI returned no image data.');
        }
        const image = body.data[0];
        if (typeof image.b64_json === 'string' && image.b64_json) return base64ToBlob(image.b64_json);
        if (typeof image.url === 'string' && image.url) {
          const imageResponse = await request('openai', image.url, {}, IMAGE_TIMEOUT_MS);
          if (!imageResponse.ok) throw new AiClientError(`Could not download OpenAI image (HTTP ${imageResponse.status}).`);
          return await imageResponse.blob();
        }
        throw new AiClientError('OpenAI returned no decodable image.');
      } catch (error) {
        if (!(error instanceof AiClientError)) throw error;
        lastError = error;
        if (error.fatal) break;
      }
    }
    if (lastError?.fatal) break;
  }
  throw lastError ?? new AiClientError('Failed to generate a 3D Zen Garden image with OpenAI.');
}

export async function generateGardenImage(
  configuration: AiClientConfiguration,
  sourceImage: Blob,
  prompt: string,
  onProgress?: (percent: number) => void,
): Promise<Blob> {
  if (!prompt.trim()) throw new Error('Enter a prompt for the garden image.');
  let progress = 0;
  const startedAt = Date.now();
  const ticker = setInterval(() => {
    progress = Math.min(99, Math.max(1, Math.floor(((Date.now() - startedAt) * 99) / 30_000)));
    onProgress?.(progress);
  }, 500);
  try {
    const result = configuration.provider === 'openai'
      ? await generateOpenAiGardenImage(configuration, sourceImage, prompt)
      : await generateGeminiGardenImage(configuration, sourceImage, prompt);
    onProgress?.(100);
    return result;
  } finally {
    clearInterval(ticker);
  }
}
