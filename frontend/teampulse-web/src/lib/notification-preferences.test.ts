import { afterEach, describe, expect, it, vi } from 'vitest';
import { updateNotificationPreferences } from './notification-preferences';

const selectedZone = 'Asia/Kolkata';

afterEach(() => {
  vi.unstubAllGlobals();
  vi.unstubAllEnvs();
});

describe('notification preference request', () => {
  it('sends the selected IANA zone identifier as the quietZone value', async () => {
    vi.stubEnv('PUBLIC_NOTIFICATION_API_URL', 'https://notification.example.test');
    const request = vi.fn().mockResolvedValue(new Response(JSON.stringify({
      localOptIn: true,
      quietStart: '22:00',
      quietEnd: '07:00',
      quietZone: selectedZone
    }), { status: 200 }));
    vi.stubGlobal('fetch', request);

    await updateNotificationPreferences({
      localOptIn: true,
      quietStart: '22:00',
      quietEnd: '07:00',
      quietZone: selectedZone
    });

    const [url, init] = request.mock.calls[0] as [URL, RequestInit];
    expect(url.href).toBe('https://notification.example.test/v1/me/notification-preferences');
    expect(init.method).toBe('PATCH');
    expect(JSON.parse(String(init.body))).toEqual({
      localOptIn: true,
      quietStart: '22:00',
      quietEnd: '07:00',
      quietZone: 'Asia/Kolkata'
    });
    expect(JSON.parse(String(init.body)).quietZone).toMatch(/^[A-Za-z_+-]+(?:\/[A-Za-z_+-]+)+$/);
  });
});
