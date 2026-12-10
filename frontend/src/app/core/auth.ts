
function read(key: string): string | null {
  try {
    return localStorage.getItem(key);
  } catch {
    return null;
  }
}

function normalizeRole(role: string): string {
  return role.toUpperCase().replace(/^ROLE_/, '');
}

export function currentRole(): string {
  return read('role') ?? '';
}

export function isAdmin(): boolean {
  return normalizeRole(currentRole()) === 'ADMIN';
}

export function isViewer(): boolean {
  return normalizeRole(currentRole()) === 'VIEWER';
}

export function currentUserName(): string {
  return read('userName') ?? '';
}

export function currentUserId(): number | null {
  const value = read('userId');

  if (!value) {
    return null;
  }

  const id = Number(value);

  return Number.isInteger(id) && id > 0 ? id : null;
}

export function storeSession(response: {
  token?: string;
  role?: string;
  name?: string;
  userId?: number;
}): void {
  if (response.token) {
    localStorage.setItem('token', response.token);
  }

  localStorage.setItem('role', response.role ?? '');
  localStorage.setItem('userName', response.name ?? '');

  if (response.userId != null) {
    localStorage.setItem('userId', String(response.userId));
  }
}

export function clearSession(): void {
  [
    'token',
    'authToken',
    'isLoggedIn',
    'role',
    'userName',
    'userId'
  ].forEach(key => localStorage.removeItem(key));
}
