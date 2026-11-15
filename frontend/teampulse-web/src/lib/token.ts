let accessToken: string | null = null;

const STORAGE_KEY = 'teampulse.accessToken';

function storage(): Storage | null {
    if (typeof window === 'undefined') return null;
    try {
        return window.sessionStorage;
    } catch {
        return null;
    }
}

export const getAccessToken = () => {
    if (accessToken !== null) return accessToken;
    try {
        accessToken = storage()?.getItem(STORAGE_KEY) ?? null;
    } catch {
        accessToken = null;
    }
    return accessToken;
};

export const setAccessToken = (value: string | null) => {
    accessToken = value;
    try {
        if (value) storage()?.setItem(STORAGE_KEY, value);
        else storage()?.removeItem(STORAGE_KEY);
    } catch {
        // Keep the in-memory session usable when browser storage is unavailable.
    }
};
