import { afterEach, describe, expect, it, vi } from 'vitest';
import { api } from './api';
import { setAccessToken } from './token';

afterEach(() => { vi.unstubAllGlobals(); vi.unstubAllEnvs(); setAccessToken(null); });

describe('typed API client', () => {
  it('sends the in-memory bearer token and disables caching', async () => {
    const request = vi.fn().mockResolvedValue(new Response(JSON.stringify({ employeeId: 'e1' }), { status: 200 }));
    vi.stubGlobal('fetch', request);
    vi.stubEnv('PUBLIC_IDENTITY_API_URL', 'https://identity.example.test');
    setAccessToken('short-lived-token');
    await expect(api<{ employeeId: string }>('identity', '/v1/me')).resolves.toEqual({ employeeId: 'e1' });
    const [, options] = request.mock.calls[0] as [URL, RequestInit];
    const headers = new Headers(options.headers);
    expect(headers.get('Authorization')).toBe('Bearer short-lived-token');
    expect(options.cache).toBe('no-store');
  });

  it('maps problem details without exposing response payloads', async () => {
    vi.stubEnv('PUBLIC_INSIGHT_API_URL', 'https://insight.example.test');
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(new Response(JSON.stringify({ title: 'Forbidden', detail: 'Team access is not available.' }), { status: 403 })));
    await expect(api('insight', '/v1/teams/unknown/insights')).rejects.toMatchObject({ status: 403, message: 'Team access is not available.' });
  });
});
