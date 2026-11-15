import { api } from './api';
import type { NotificationPreference } from './types';
import type { NotificationPreferenceUpdate } from './time-zones';

export function updateNotificationPreferences(update: NotificationPreferenceUpdate) {
  return api<NotificationPreference>('notification', '/v1/me/notification-preferences', {
    method: 'PATCH',
    body: JSON.stringify(update)
  });
}
