import { describe, expect, it } from 'vitest';
import { buildPreferenceUpdate, isIanaTimeZone, searchTimeZones } from './time-zones';

describe('notification time zones', () => {
  it('searches by IANA identifier and readable location', () => {
    expect(searchTimeZones('Asia/Kolkata').map(({ value }) => value)).toContain('Asia/Kolkata');
    expect(searchTimeZones('Kolkata').map(({ value }) => value)).toContain('Asia/Kolkata');
  });

  it('sends the selected IANA identifier as quietZone', () => {
    const update = buildPreferenceUpdate(true, '22:00', '07:00', 'Asia/Kolkata');

    expect(isIanaTimeZone(update.quietZone ?? '')).toBe(true);
    expect(update).toEqual({
      localOptIn: true,
      quietStart: '22:00',
      quietEnd: '07:00',
      quietZone: 'Asia/Kolkata'
    });
  });

  it('does not resubmit an unsupported legacy value when only other preferences change', () => {
    expect(buildPreferenceUpdate(true, '22:00', '07:00', 'Legacy/Unknown', true))
      .toEqual({ localOptIn: true });
    expect(() => buildPreferenceUpdate(true, '22:00', '07:00', 'Legacy/Unknown'))
      .toThrow('Choose a supported IANA time zone');
  });
});
