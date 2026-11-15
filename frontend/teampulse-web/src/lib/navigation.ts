import type { Role } from './types';
export interface NavItem { label: string; href: string; roles: Role[] }
export const navItems: NavItem[] = [
  { label: 'Overview', href: '/dashboard', roles: ['EMPLOYEE', 'MANAGER'] },
  { label: 'Overview', href: '/admin/overview', roles: ['ADMIN'] },
  { label: 'My habits', href: '/habits', roles: ['EMPLOYEE', 'MANAGER'] },
  { label: 'Challenges', href: '/challenges', roles: ['EMPLOYEE', 'MANAGER'] },
  { label: 'My insights', href: '/analytics', roles: ['EMPLOYEE', 'MANAGER'] },
  { label: 'Team insights', href: '/manager', roles: ['MANAGER'] },
  { label: 'Notifications', href: '/notifications', roles: ['EMPLOYEE', 'MANAGER'] },
  { label: 'Administration', href: '/admin', roles: ['ADMIN'] },
  { label: 'Challenge management', href: '/admin/challenges', roles: ['ADMIN'] }
];
export const visibleNavigation = (roles: Role[]) => navItems.filter((item) => item.roles.some((role) => roles.includes(role)));
export const canVisit = (path: string, roles: Role[]) => visibleNavigation(roles).some((item) => path === item.href || path.startsWith(`${item.href}/`));

export type AuthGateState = 'public' | 'loading' | 'redirect' | 'authenticated';

export function authGateState(isPublicRoute: boolean, restoring: boolean, authenticated: boolean): AuthGateState {
  if (isPublicRoute) return 'public';
  if (restoring) return 'loading';
  return authenticated ? 'authenticated' : 'redirect';
}
