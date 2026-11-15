export interface TimeZoneOption {
  value: string;
  label: string;
  location: string;
}

const FALLBACK_TIME_ZONES = [
  'America/Los_Angeles',
  'America/New_York',
  'America/Toronto',
  'America/Sao_Paulo',
  'Europe/London',
  'Europe/Paris',
  'Europe/Berlin',
  'Africa/Johannesburg',
  'Asia/Dubai',
  'Asia/Kolkata',
  'Asia/Singapore',
  'Asia/Tokyo',
  'Australia/Sydney',
  'Pacific/Auckland'
];
const SUPPORTED_IANA_ALIASES = ['Asia/Kolkata'];

function isRuntimeSupported(identifier: string): boolean {
  try {
    new Intl.DateTimeFormat('en', { timeZone: identifier });
    return true;
  } catch {
    return false;
  }
}

function supportedTimeZones(): string[] {
  const intl = Intl as typeof Intl & {
    supportedValuesOf?: (key: 'timeZone') => string[];
  };
  const values = intl.supportedValuesOf?.('timeZone') ?? FALLBACK_TIME_ZONES;
  const verified = [...values, ...SUPPORTED_IANA_ALIASES].filter(isRuntimeSupported);
  return [...new Set(['UTC', ...verified])].sort((a, b) => a.localeCompare(b));
}

function locationName(identifier: string): string {
  if (identifier === 'UTC') return 'Coordinated Universal Time';
  return identifier
    .split('/')
    .slice(1)
    .join(' / ')
    .replaceAll('_', ' ');
}

export const TIME_ZONE_OPTIONS: TimeZoneOption[] = supportedTimeZones().map((value) => {
  const location = locationName(value);
  return { value, location, label: `${location} — ${value}` };
});

const supportedIdentifiers = new Set(TIME_ZONE_OPTIONS.map(({ value }) => value));

export function isIanaTimeZone(value: string): boolean {
  return supportedIdentifiers.has(value);
}

export function searchTimeZones(query: string): TimeZoneOption[] {
  const search = query.trim().toLocaleLowerCase();
  if (!search) return TIME_ZONE_OPTIONS;
  return TIME_ZONE_OPTIONS.filter(({ value, label, location }) =>
    `${value} ${label} ${location}`.toLocaleLowerCase().includes(search)
  );
}

export interface NotificationPreferenceUpdate {
  localOptIn: boolean;
  quietStart?: string | null;
  quietEnd?: string | null;
  quietZone?: string | null;
}

export function buildPreferenceUpdate(
  localOptIn: boolean,
  quietStart: string,
  quietEnd: string,
  quietZone: string,
  preserveLegacyZone = false
): NotificationPreferenceUpdate {
  if (preserveLegacyZone) return { localOptIn };

  const hasAny = Boolean(quietStart || quietEnd || quietZone);
  const hasAll = Boolean(quietStart && quietEnd && quietZone);
  if (hasAny && !hasAll) {
    throw new Error('Enter a quiet-hours start, end and time zone together, or clear all three.');
  }
  if (!hasAll) {
    return { localOptIn, quietStart: null, quietEnd: null, quietZone: null };
  }
  if (!isIanaTimeZone(quietZone)) {
    throw new Error('Choose a supported IANA time zone before saving quiet hours.');
  }

  return { localOptIn, quietStart, quietEnd, quietZone };
}
