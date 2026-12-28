export type Offer = {
  id: number;
  title: string;
  description: string | null;
  location: string;
  contract: string;
  closes_on?: string | null;
  min_years?: number | null;
  salary_min?: number | null;
  salary_max?: number | null;
  currency?: string | null;
  remote_policy?: string | null;
  department?: string | null;
  created_at?: string | null;
  company_name?: string | null;
  career_slug?: string | null;
};

export type Application = {
  id: number;
  candidate_id: number;
  offer_id: number;
  offer_title?: string;
  stage_id: number;
  rejected_at: string | null;
  rejection_reason?: string | null;
  created_at?: string;
  source?: string | null;
  cover_letter?: string | null;
  expected_salary?: number | null;
  city?: string | null;
  availability?: string | null;
  level?: string | null;
  potential_duplicate?: boolean;
  auto_advanced?: boolean;
  name: string;
  email?: string | null;
  total: number | null;
  original_score?: number | null;
  correction?: number | null;
  model_version?: string | null;
  detail: {
    missing: string[];
    knockout: string[];
    matched?: string[];
    skills_score?: number;
    experience_score?: number;
    location_score?: number;
    salary_score?: number;
  } | null;
};

export type Stage = { id: number; label: string; position: number; offer_id: number; title: string };

export type AuthUser = {
  user_id?: number;
  email?: string;
  role: string;
  company_id: number;
  company_name?: string;
};

export type TokenResponse = {
  access_token: string;
  refresh_token: string;
  user_id?: number;
  email?: string;
  role?: string;
  company_id?: number;
  company_name?: string;
};

function decodeJwtPayload(token: string): Record<string, unknown> | null {
  try {
    const part = token.split('.')[1];
    if (!part) return null;
    const base64 = part.replace(/-/g, '+').replace(/_/g, '/');
    const json = decodeURIComponent(
      atob(base64)
        .split('')
        .map(c => '%' + ('00' + c.charCodeAt(0).toString(16)).slice(-2))
        .join('')
    );
    return JSON.parse(json) as Record<string, unknown>;
  } catch {
    return null;
  }
}

export function getSessionUser(): AuthUser | null {
  const token = sessionStorage.getItem('access');
  if (!token) return null;
  const raw = sessionStorage.getItem('user');
  if (raw) {
    try {
      const parsed = JSON.parse(raw) as AuthUser;
      if (parsed.role) return parsed;
    } catch { /* fallback to jwt */ }
  }
  const claims = decodeJwtPayload(token);
  if (!claims) return null;
  return {
    user_id: claims.sub ? Number(claims.sub) : undefined,
    role: String(claims.role ?? ''),
    company_id: Number(claims.company ?? 0),
    email: claims.email ? String(claims.email) : undefined,
    company_name: claims.company_name ? String(claims.company_name) : undefined
  };
}

export const save = (t: TokenResponse) => {
  sessionStorage.setItem('access', t.access_token);
  sessionStorage.setItem('refresh', t.refresh_token);
  const claims = decodeJwtPayload(t.access_token);
  const user: AuthUser = {
    user_id: t.user_id ?? (claims?.sub ? Number(claims.sub) : undefined),
    email: t.email ?? sessionStorage.getItem('user_email') ?? undefined,
    role: t.role ?? String(claims?.role ?? ''),
    company_id: t.company_id ?? Number(claims?.company ?? 0),
    company_name: t.company_name
  };
  sessionStorage.setItem('user', JSON.stringify(user));
};

export const clearSession = () => {
  sessionStorage.removeItem('access');
  sessionStorage.removeItem('refresh');
  sessionStorage.removeItem('user');
  sessionStorage.removeItem('user_email');
};

async function parseBody(r: Response): Promise<unknown> {
  const text = await r.text();
  if (!text || !text.trim()) return null;
  try {
    return JSON.parse(text);
  } catch {
    return { error: text.slice(0, 240) };
  }
}

export async function api<T>(path: string, method = 'GET', body?: object, retry = true): Promise<T> {
  const headers: Record<string, string> = { 'Content-Type': 'application/json' };
  const token = sessionStorage.getItem('access');
  if (token) headers.Authorization = `Bearer ${token}`;

  const r = await fetch('/api/v1' + path, {
    method,
    body: body !== undefined ? JSON.stringify(body) : undefined,
    headers
  });

  if (r.status === 401 && retry && sessionStorage.getItem('refresh') && !path.startsWith('/auth/')) {
    try {
      const refreshed = await api<TokenResponse>('/auth/refresh', 'POST', { refresh_token: sessionStorage.getItem('refresh') }, false);
      save(refreshed);
    } catch {
      clearSession();
      throw new Error('Session expirée, reconnectez-vous.');
    }
    return api<T>(path, method, body, false);
  }

  const data = (await parseBody(r)) as Record<string, unknown> | null;
  if (!r.ok) {
    const serverMsg = data && typeof data === 'object' && typeof data.error === 'string' && data.error.trim()
      ? data.error
      : '';
    if (serverMsg) throw new Error(serverMsg);
    if (r.status === 401) throw new Error('Authentification requise.');
    if (r.status === 403) throw new Error('Votre rôle ne permet pas cette action.');
    if (r.status === 404) throw new Error('Ressource introuvable.');
    if (r.status >= 500) throw new Error(`Erreur serveur (${r.status}).`);
    throw new Error(`Erreur HTTP ${r.status}`);
  }
  return (data ?? {}) as T;
}
