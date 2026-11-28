export type Role = 'EMPLOYEE' | 'MANAGER' | 'ADMIN';
export const ACTIVITY_TYPES = ['WALKING', 'RUNNING', 'CYCLING', 'SWIMMING', 'YOGA', 'MEDITATION', 'WORKOUT', 'OTHER'] as const;
export interface Me { employeeId: string; roles: Role[]; teamIds: string[]; status: string }
export interface Team { teamId: string; displayName: string }
export interface Habit { habitId: string; title: string; activityType: string; cadence: string; visibility: string; createdAt: string; updatedAt: string }
export interface Challenge { challengeId: string; teamId: string; name: string; startAt: string; endAt: string; eligibleActivityTypes: string[]; pointsPerActivity: number; badgeRules: { badgeCode: string; minimumProgress: number }[]; status: 'ACTIVE' | 'ARCHIVED' }
export interface Participation { participationId: string; challengeId: string; status: string; progressValue: number; progressUnit: string; leaderboardOptIn: boolean; joinedAt: string; leftAt: string | null; badges: string[] }
export interface Badge { badgeAwardId: string; challengeId: string; badgeCode: string; awardedAt: string }
export interface EmployeeInsights { from: string; to: string; activityType: string; activityTrend: { date: string; completions: number }[]; activities: { items: { activityType: string; completedAt: string }[]; hasMore: boolean }; streaks: { streakId: string; currentCount: number; bestCount: number }[]; challenges: { challengeId: string; progressValue: number; progressUnit: string; updatedAt: string }[]; badges: Badge[] }
export interface TeamInsights { periodStart: string; periodEnd: string; suppressed: boolean; participantCount?: number; metrics?: Record<string, number> }
export interface NotificationPreference { localOptIn: boolean; quietStart: string | null; quietEnd: string | null; quietZone: string | null }
export interface Notification { id: string; templateKey: string; status: string; createdAt: string; readAt: string | null }
export interface Problem { title?: string; detail?: string; status?: number }
