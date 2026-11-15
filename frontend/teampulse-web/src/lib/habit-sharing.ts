import { api } from './api';
import type { Role } from './types';

export const SHAREABLE_HABIT_FIELDS = ['TITLE', 'ACTIVITY_TYPE', 'CADENCE'] as const;

export function canManageHabitSharing(roles: readonly Role[]): boolean {
  return roles.includes('EMPLOYEE') || roles.includes('MANAGER');
}

export async function shareHabitWithTeam(habitId: string, teamId: string): Promise<void> {
  await api<void>('habit', `/v1/habits/${habitId}/shares/${teamId}`, {
    method: 'PUT',
    body: JSON.stringify({ sharedFields: SHAREABLE_HABIT_FIELDS })
  });
}
