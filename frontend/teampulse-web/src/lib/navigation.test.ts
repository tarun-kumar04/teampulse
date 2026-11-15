import { describe, expect, it } from 'vitest';
import { authGateState, canVisit, visibleNavigation } from './navigation';

describe('role-aware navigation', () => {
  it('limits manager navigation to aggregates and personal pages', () => {
    const items = visibleNavigation(['MANAGER']);
    expect(items.some((item) => item.href === '/manager')).toBe(true);
    expect(items.some((item) => item.href === '/habits')).toBe(true);
    expect(items.some((item) => item.href === '/admin')).toBe(false);
  });
  it('does not grant wellness routes to admin-only users', () => {
    expect(canVisit('/analytics', ['ADMIN'])).toBe(false);
    expect(canVisit('/notifications', ['ADMIN'])).toBe(false);
    expect(canVisit('/admin', ['ADMIN'])).toBe(true);
    expect(canVisit('/admin/overview', ['ADMIN'])).toBe(true);
  });
});

describe('administrator challenge access', () => {
  it('exposes challenge management only to administrators', () => {
    expect(canVisit('/admin/challenges', ['ADMIN'])).toBe(true);
    expect(canVisit('/admin/challenges', ['MANAGER'])).toBe(false);
    expect(canVisit('/admin/challenges', ['EMPLOYEE'])).toBe(false);
  });
  it('does not expose personal challenge pages to admin-only users', () => {
    expect(canVisit('/admin/overview', ['EMPLOYEE'])).toBe(false);
    expect(canVisit('/challenges', ['ADMIN'])).toBe(false);
    expect(canVisit('/analytics', ['ADMIN'])).toBe(false);
  });
});

describe('protected route restoration gate', () => {
  it('keeps protected routes loading while a stored session is being validated', () => {
    expect(authGateState(false, true, false)).toBe('loading');
  });

  it('redirects only after restoration confirms there is no session', () => {
    expect(authGateState(false, false, false)).toBe('redirect');
    expect(authGateState(false, false, true)).toBe('authenticated');
  });
});
