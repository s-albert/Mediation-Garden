export type AiProvider = 'gemini' | 'openai';
export type AiKeyStorage = 'session' | 'persistent';

export interface AiPreferences {
  provider: AiProvider;
  keyStorage: AiKeyStorage;
  baseUrls: Record<AiProvider, string>;
  persistentKeys: Partial<Record<AiProvider, string>>;
}

export const DEFAULT_AI_PREFERENCES: AiPreferences = {
  provider: 'gemini',
  keyStorage: 'session',
  baseUrls: {
    gemini: 'https://generativelanguage.googleapis.com/v1beta',
    openai: 'https://api.openai.com/v1',
  },
  persistentKeys: {},
};

function isRecord(value: unknown): value is Record<string, unknown> {
  return typeof value === 'object' && value !== null && !Array.isArray(value);
}

export function createDefaultAiPreferences(): AiPreferences {
  return {
    ...DEFAULT_AI_PREFERENCES,
    baseUrls: { ...DEFAULT_AI_PREFERENCES.baseUrls },
    persistentKeys: {},
  };
}

export function parseAiPreferences(value: unknown): AiPreferences {
  if (!isRecord(value)) throw new Error('Invalid AI settings.');
  if (value.provider !== 'gemini' && value.provider !== 'openai') {
    throw new Error('Invalid selected AI provider.');
  }
  if (value.keyStorage !== 'session' && value.keyStorage !== 'persistent') {
    throw new Error('Invalid AI key storage mode.');
  }
  if (!isRecord(value.baseUrls) || !isRecord(value.persistentKeys)) {
    throw new Error('Invalid AI provider settings.');
  }
  const geminiBaseUrl = value.baseUrls.gemini;
  const openAiBaseUrl = value.baseUrls.openai;
  if (
    typeof geminiBaseUrl !== 'string' ||
    geminiBaseUrl.length > 2048 ||
    typeof openAiBaseUrl !== 'string' ||
    openAiBaseUrl.length > 2048
  ) {
    throw new Error('Invalid AI provider URL.');
  }
  const baseUrls: Record<AiProvider, string> = {
    gemini: geminiBaseUrl,
    openai: openAiBaseUrl,
  };
  const persistentKeys: Partial<Record<AiProvider, string>> = {};
  for (const provider of ['gemini', 'openai'] as const) {
    const key = value.persistentKeys[provider];
    if (key !== undefined) {
      if (typeof key !== 'string' || key.length === 0 || key.length > 4096 || /\s/.test(key)) {
        throw new Error(`Invalid stored ${provider} API key.`);
      }
      persistentKeys[provider] = key;
    }
  }
  return { provider: value.provider, keyStorage: value.keyStorage, baseUrls, persistentKeys };
}
