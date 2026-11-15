declare global {
  namespace App {}
  interface ImportMetaEnv {
    readonly PUBLIC_IDENTITY_API_URL?: string;
    readonly PUBLIC_HABIT_API_URL?: string;
    readonly PUBLIC_CHALLENGE_API_URL?: string;
    readonly PUBLIC_EVENT_API_URL?: string;
    readonly PUBLIC_INSIGHT_API_URL?: string;
    readonly PUBLIC_NOTIFICATION_API_URL?: string;
  }
}

export {};
