import { describe, expect, it } from 'vitest';
import {
  cleanAndValidateAiKey,
  normalizeAiBaseUrl,
  parseGeminiTextResponse,
  parseOpenAiChatResponse,
  scoreGeminiModel,
} from './aiClients';

describe('AI client validation and response parsing', () => {
  it('cleans pasted API keys and rejects empty, whitespace, and oversized values', () => {
    expect(cleanAndValidateAiKey('  "test-key"  ')).toBe('test-key');
    expect(() => cleanAndValidateAiKey('')).toThrow('cannot be empty');
    expect(() => cleanAndValidateAiKey('key with spaces')).toThrow('cannot contain spaces');
    expect(() => cleanAndValidateAiKey('k'.repeat(4097))).toThrow('maximum allowed length');
  });

  it('requires HTTPS endpoints except on localhost and removes trailing slashes', () => {
    expect(normalizeAiBaseUrl('openai', 'https://api.openai.com/v1/')).toBe('https://api.openai.com/v1');
    expect(normalizeAiBaseUrl('openai', 'http://localhost:3000/proxy')).toBe('http://localhost:3000/proxy');
    expect(() => normalizeAiBaseUrl('openai', 'http://example.com/v1')).toThrow('must use HTTPS');
    expect(() => normalizeAiBaseUrl('gemini', 'https://generativelanguage.googleapis.com')).toThrow('version path');
    expect(() => normalizeAiBaseUrl('openai', 'https://user:pass@example.com/v1')).toThrow('cannot include credentials');
  });

  it('parses valid provider text responses and returns null for missing content', () => {
    expect(parseOpenAiChatResponse({ choices: [{ message: { content: '  modified chant  ' } }] }))
      .toBe('modified chant');
    expect(parseOpenAiChatResponse({ choices: [] })).toBeNull();
    expect(parseGeminiTextResponse({
      candidates: [{ content: { parts: [{ text: 'modified ' }, { text: 'chant' }] } }],
    })).toBe('modified chant');
    expect(parseGeminiTextResponse({ candidates: [] })).toBeNull();
  });

  it('ranks compatible Gemini image and text models ahead of unrelated models', () => {
    expect(scoreGeminiModel('imagen-3.0-generate-002', true))
      .toBeGreaterThan(scoreGeminiModel('gemini-2.0-flash', true));
    expect(scoreGeminiModel('gemini-2.0-flash', false))
      .toBeGreaterThan(scoreGeminiModel('gemini-1.5-pro', false));
    expect(scoreGeminiModel('imagen-3.0-generate-002', false)).toBe(-500);
  });
});
