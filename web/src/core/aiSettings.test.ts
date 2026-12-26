import { describe, expect, it } from 'vitest';
import { createDefaultAiPreferences, parseAiPreferences } from './aiSettings';

describe('AI preferences', () => {
  it('returns independent default preferences', () => {
    const first = createDefaultAiPreferences();
    first.baseUrls.openai = 'https://proxy.example/v1';
    expect(createDefaultAiPreferences().baseUrls.openai).toBe('https://api.openai.com/v1');
  });

  it('rejects malformed provider URLs and persistent keys', () => {
    const preferences = createDefaultAiPreferences();
    expect(() => parseAiPreferences({
      ...preferences,
      baseUrls: { ...preferences.baseUrls, gemini: 42 },
    })).toThrow('Invalid AI provider URL');
    expect(() => parseAiPreferences({
      ...preferences,
      persistentKeys: { openai: 'key with spaces' },
    })).toThrow('Invalid stored openai API key');
  });
});
