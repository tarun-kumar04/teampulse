import { api } from './api';
import { ApiError } from './api';
import { getAccessToken, setAccessToken } from './token';
import type { Me, Team } from './types';

interface LoginResponse {
  accessToken: string;
  tokenType: string;
  expiresIn: number;
  employeeId: string;
}

const INVALID_LOGIN_RESPONSE = 'The identity service returned an invalid sign-in response.';
const EMPLOYEE_ID_PATTERN = /^[0-9a-f]{8}-[0-9a-f]{4}-[1-8][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i;

function safeLoginError(reason: unknown): string {
  if (reason instanceof ApiError) {
    if (reason.status === 401) return 'Username or password is incorrect.';
    if (reason.status === 0 || reason.status >= 500) return 'The sign-in service is unavailable. Please try again later.';
  }
  if (reason instanceof TypeError) return 'Unable to reach the sign-in service. Check your connection and try again.';
  if (reason instanceof Error && reason.message === INVALID_LOGIN_RESPONSE) return INVALID_LOGIN_RESPONSE;
  return 'Sign-in could not be completed. Please try again.';
}

class Session {
  me = $state<Me | null>(null);
  teams = $state<Team[]>([]);
  busy = $state(false);
  error = $state('');
  restored = $state(false);
  private generation = 0;
  private restoration: Promise<void> | null = null;

  get authenticated() {
    return this.me !== null;
  }

  get hasSession() {
    return this.authenticated || getAccessToken() !== null;
  }

  async restore() {
    if (this.restored) return;
    if (this.restoration) return this.restoration;

    const generation = this.generation;
    const token = getAccessToken();
    this.busy = Boolean(token);
    this.restoration = (async () => {
      if (!token) return;
      try {
        await this.establish(token, generation);
      } catch {
        // An expired or invalid stored token is cleared by establish().
        this.error = '';
      }
    })().finally(() => {
      if (generation === this.generation) {
        this.restored = true;
        this.busy = false;
      }
      this.restoration = null;
    });
    return this.restoration;
  }

  async login(username: string, password: string) {
    this.clear();
    const generation = this.generation;
    this.busy = true;
    this.error = '';

    try {
      const result = await api<LoginResponse>('identity', '/v1/auth/login', {
        method: 'POST',
        body: JSON.stringify({ username: username.trim(), password })
      });

      if (
        typeof result?.accessToken !== 'string' || !result.accessToken.trim() ||
        result.tokenType !== 'Bearer' ||
        typeof result.expiresIn !== 'number' || !Number.isFinite(result.expiresIn) || result.expiresIn <= 0 ||
        typeof result.employeeId !== 'string' || !EMPLOYEE_ID_PATTERN.test(result.employeeId)
      ) {
        throw new Error(INVALID_LOGIN_RESPONSE);
      }

      await this.establish(result.accessToken.trim(), generation);
      this.restored = true;
    } catch (reason) {
      this.clear();
      this.error = safeLoginError(reason);
      throw new Error(this.error);
    } finally {
      this.busy = false;
    }
  }

  async establish(token: string, generation = this.generation) {
    setAccessToken(token);

    this.busy = true;
    this.error = '';

    try {
      const [me, teams] = await Promise.all([
        api<Me>('identity', '/v1/me'),
        api<Team[]>('identity', '/v1/me/teams')
      ]);

      if (generation !== this.generation) return;
      this.me = me;
      this.teams = teams;
    } catch (error) {
      if (generation === this.generation) {
        this.clear();
        this.error = error instanceof Error
          ? error.message
          : 'Unable to verify your session.';
      }
      throw error;
    } finally {
      if (generation === this.generation) this.busy = false;
    }
  }

  clear() {
    this.generation += 1;
    setAccessToken(null);
    this.me = null;
    this.teams = [];
    this.error = '';
    this.busy = false;
    this.restored = true;
  }
}

export const session = new Session();

export function listenForUnauthorized(onExpired: () => void) {
  const handler = () => {
    if (!session.hasSession) return;
    session.clear();
    onExpired();
  };

  window.addEventListener('teampulse:unauthorized', handler);
  return () => window.removeEventListener('teampulse:unauthorized', handler);
}
