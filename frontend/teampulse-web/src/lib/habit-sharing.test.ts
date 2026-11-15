import { afterEach, describe, expect, it, vi } from 'vitest';
import { canManageHabitSharing, shareHabitWithTeam } from './habit-sharing';
import { setAccessToken } from './token';

const habitId = '128c2212-7d82-4d24-9230-7e865bbbf15b';
const teamId = '328c2212-7d82-4d24-9230-7e865bbbf15b';

afterEach(() => {
  vi.unstubAllGlobals();
  vi.unstubAllEnvs();
  setAccessToken(null);
});

describe('explicit habit sharing request', () => {
  it('sends an authenticated owner share grant to the team-scoped endpoint', async () => {
    vi.stubEnv('PUBLIC_HABIT_API_URL', 'https://habit.example.test');
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(new Response(null, { status: 204 })));
    setAccessToken('test-access-token');

    const employeeOwnedHabitFromCollection = { habitId };
    await shareHabitWithTeam(employeeOwnedHabitFromCollection.habitId, teamId);

    const [url, init] = vi.mocked(fetch).mock.calls[0] as unknown as [URL, RequestInit];
    expect(url.href).toBe(`https://habit.example.test/v1/habits/${habitId}/shares/${teamId}`);
    expect(init.method).toBe('PUT');
    expect(new Headers(init.headers).get('Authorization')).toBe('Bearer test-access-token');
    expect(JSON.parse(String(init.body))).toEqual({
      sharedFields: ['TITLE', 'ACTIVITY_TYPE', 'CADENCE']
    });
  });

  it('allows Employee and Manager owners to share, but not Admin-only principals', () => {
    expect(canManageHabitSharing(['EMPLOYEE'])).toBe(true);
    expect(canManageHabitSharing(['MANAGER'])).toBe(true);
    expect(canManageHabitSharing(['ADMIN'])).toBe(false);
    expect(canManageHabitSharing([])).toBe(false);
  });
});
