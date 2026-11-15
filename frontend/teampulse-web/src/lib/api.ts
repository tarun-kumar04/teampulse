import { getAccessToken } from './token';

export class ApiError extends Error {
  constructor(message: string, readonly status: number) { super(message); this.name = 'ApiError'; }
}

export type Service = 'identity' | 'habit' | 'challenge' | 'event' | 'insight' | 'notification';

export async function api<T>(service: Service, path: string, init: RequestInit = {}): Promise<T> {
  const origin = import.meta.env[`PUBLIC_${service.toUpperCase()}_API_URL` as keyof ImportMetaEnv]?.trim();
  if (!origin) throw new ApiError(`${service} API is not configured.`, 0);
  const url = new URL(path, origin.endsWith('/') ? origin : `${origin}/`);
  if (url.protocol !== 'https:' && !['localhost', '127.0.0.1'].includes(url.hostname)) throw new ApiError('API endpoints must use HTTPS.', 0);
  const headers = new Headers(init.headers);
  headers.set('Accept', 'application/json, application/problem+json');
  const token = getAccessToken();
  if (token) headers.set('Authorization', `Bearer ${token}`);
  if (init.body !== undefined) headers.set('Content-Type', 'application/json');
  const response = await fetch(url, { ...init, headers, cache: 'no-store' });
  if (!response.ok) {
    if (response.status === 401 && token && typeof window !== 'undefined') {
      window.dispatchEvent(new Event('teampulse:unauthorized'));
    }
    let detail = `Request failed (${response.status}).`;
    try {
      const problem = await response.json() as { detail?: string; title?: string };
      detail = problem.detail || problem.title || detail;
    } catch { /* Do not expose raw response bodies. */ }
    throw new ApiError(detail, response.status);
  }
  if (response.status === 204) return undefined as T;
  return response.json() as Promise<T>;
}

export const idempotencyKey = () => crypto.randomUUID();
