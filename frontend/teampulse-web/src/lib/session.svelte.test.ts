import { afterEach, describe, expect, it, vi } from 'vitest';
import { api } from './api';
import { getAccessToken, setAccessToken } from './token';
import { listenForUnauthorized, session } from './session.svelte';

const employeeId = '128c2212-7d82-4d24-9230-7e865bbbf15b';
const token = 'short-lived-access-token';
const profile = { employeeId, roles: ['EMPLOYEE'], teamIds: ['team-1'], status: 'ACTIVE' };
const teams = [{ teamId: 'team-1', displayName: 'Product' }];
const loginBody = { accessToken: token, tokenType: 'Bearer', expiresIn: 900, employeeId };

function response(body: unknown, status = 200) {
  return new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json' } });
}

function configureIdentityApi() {
  vi.stubEnv('PUBLIC_IDENTITY_API_URL', 'https://identity.example.test');
}

afterEach(() => {
  session.clear();
  vi.unstubAllGlobals();
  vi.unstubAllEnvs();
});

describe('username/password session', () => {
  it('posts credentials to the configured Identity Service and establishes profile and teams', async () => {
    configureIdentityApi();
    const request = vi.fn(async (input: URL | RequestInfo, init?: RequestInit) => {
      const url = new URL(String(input));
      if (url.pathname === '/v1/auth/login') return response(loginBody);
      if (url.pathname === '/v1/me') return response(profile);
      if (url.pathname === '/v1/me/teams') return response(teams);
      return response({ title: 'Not found' }, 404);
    });
    vi.stubGlobal('fetch', request);

    await session.login('  employee.username  ', 'employee-password');

    const [loginUrl, loginInit] = request.mock.calls[0] as [URL, RequestInit];
    expect(loginUrl.href).toBe('https://identity.example.test/v1/auth/login');
    expect(loginInit.method).toBe('POST');
    expect(JSON.parse(String(loginInit.body))).toEqual({ username: 'employee.username', password: 'employee-password' });
    expect(new Headers(loginInit.headers).get('Authorization')).toBeNull();
    expect(request).toHaveBeenCalledTimes(3);
    expect(request.mock.calls.slice(1).map(([url]) => new URL(String(url)).pathname)).toEqual([
      '/v1/me',
      '/v1/me/teams'
    ]);
    expect(session.me).toEqual(profile);
    expect(session.teams).toEqual(teams);
    expect(getAccessToken()).toBe(token);
    expect(sessionStorage.getItem('teampulse.accessToken')).toBe(token);
    expect(sessionStorage.length).toBe(1);
  });

  it.each([
    [{ ...loginBody, accessToken: ' ' }],
    [{ ...loginBody, tokenType: 'Basic' }],
    [{ ...loginBody, expiresIn: 0 }],
    [{ ...loginBody, expiresIn: Number.NaN }],
    [{ ...loginBody, employeeId: 'not-an-id' }],
    [{}]
  ])('rejects malformed login responses safely', async (body) => {
    configureIdentityApi();
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(response(body)));

    await expect(session.login('employee.username', 'employee-password')).rejects.toThrow(
      'The identity service returned an invalid sign-in response.'
    );
    expect(getAccessToken()).toBeNull();
    expect(session.authenticated).toBe(false);
  });

  it('reports incorrect credentials without exposing backend response details', async () => {
    configureIdentityApi();
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(response({ detail: 'sensitive diagnostic' }, 401)));

    await expect(session.login('employee.username', 'wrong-password')).rejects.toThrow('Username or password is incorrect.');
    expect(session.error).toBe('Username or password is incorrect.');
    expect(session.error).not.toContain('sensitive diagnostic');
    expect(getAccessToken()).toBeNull();
  });

  it('handles network failures and unavailable Identity Service', async () => {
    configureIdentityApi();
    vi.stubGlobal('fetch', vi.fn().mockRejectedValue(new TypeError('network details')));
    await expect(session.login('employee.username', 'password')).rejects.toThrow(
      'Unable to reach the sign-in service. Check your connection and try again.'
    );

    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(response({ detail: 'internal details' }, 503)));
    await expect(session.login('employee.username', 'password')).rejects.toThrow(
      'The sign-in service is unavailable. Please try again later.'
    );
  });

  it('clears partial session state when profile or team establishment fails', async () => {
    configureIdentityApi();
    const request = vi.fn(async (input: URL | RequestInfo) => {
      const path = new URL(String(input)).pathname;
      if (path === '/v1/auth/login') return response(loginBody);
      if (path === '/v1/me') return response({ detail: 'private service diagnostics' }, 503);
      return response(teams);
    });
    vi.stubGlobal('fetch', request);

    await expect(session.login('employee.username', 'employee-password')).rejects.toThrow(
      'The sign-in service is unavailable. Please try again later.'
    );
    expect(request).toHaveBeenCalledTimes(3);
    expect(getAccessToken()).toBeNull();
    expect(session.me).toBeNull();
    expect(session.teams).toEqual([]);
  });

  it('restores a persisted token once and reloads the employee and teams before marking ready', async () => {
    configureIdentityApi();
    sessionStorage.setItem('teampulse.accessToken', token);
    session.restored = false;
    const request = vi.fn(async (input: URL | RequestInfo) => {
      const path = new URL(String(input)).pathname;
      if (path === '/v1/me') return response(profile);
      if (path === '/v1/me/teams') return response(teams);
      return response({ title: 'Not found' }, 404);
    });
    vi.stubGlobal('fetch', request);

    const firstRestore = session.restore();
    const secondRestore = session.restore();
    expect(session.restored).toBe(false);
    await Promise.all([firstRestore, secondRestore]);

    expect(request).toHaveBeenCalledTimes(2);
    expect(request.mock.calls.map(([url]) => new URL(String(url)).pathname).sort())
      .toEqual(['/v1/me', '/v1/me/teams']);
    expect(session.me).toEqual(profile);
    expect(session.teams).toEqual(teams);
    expect(session.authenticated).toBe(true);
    expect(session.restored).toBe(true);
    expect(getAccessToken()).toBe(token);
  });

  it('clears an invalid persisted token and never exposes it as an authenticated session', async () => {
    configureIdentityApi();
    sessionStorage.setItem('teampulse.accessToken', token);
    session.restored = false;
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(response({ detail: 'expired token' }, 401)));

    await session.restore();

    expect(sessionStorage.getItem('teampulse.accessToken')).toBeNull();
    expect(getAccessToken()).toBeNull();
    expect(session.me).toBeNull();
    expect(session.teams).toEqual([]);
    expect(session.authenticated).toBe(false);
    expect(session.restored).toBe(true);
  });

  it('clears the in-memory token and all session state on logout', async () => {
    configureIdentityApi();
    vi.stubGlobal('fetch', vi.fn(async (input: URL | RequestInfo) => {
      const path = new URL(String(input)).pathname;
      if (path === '/v1/auth/login') return response(loginBody);
      if (path === '/v1/me') return response(profile);
      return response(teams);
    }));
    await session.login('employee.username', 'employee-password');

    session.clear();

    expect(getAccessToken()).toBeNull();
    expect(session.me).toBeNull();
    expect(session.teams).toEqual([]);
    expect(session.authenticated).toBe(false);
    expect(sessionStorage.length).toBe(0);
  });

  it('clears an expired session and requests one protected-route redirect after a 401', async () => {
    configureIdentityApi();
    const request = vi.fn(async (input: URL | RequestInfo) => {
      const path = new URL(String(input)).pathname;
      if (path === '/v1/auth/login') return response(loginBody);
      if (path === '/v1/me') return response(profile);
      if (path === '/v1/me/teams') return response(teams);
      return response({ detail: 'private diagnostics' }, 401);
    });
    vi.stubGlobal('fetch', request);
    await session.login('employee.username', 'employee-password');
    const redirectToLogin = vi.fn();
    const unsubscribe = listenForUnauthorized(redirectToLogin);

    await expect(api('habit', '/v1/habits')).rejects.toMatchObject({ status: 401 });
    await expect(api('habit', '/v1/habits')).rejects.toMatchObject({ status: 401 });

    expect(getAccessToken()).toBeNull();
    expect(session.authenticated).toBe(false);
    expect(redirectToLogin).toHaveBeenCalledTimes(1);
    unsubscribe();
  });
});
