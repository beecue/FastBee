import { CanceledError } from 'axios';
export const PASSWORD_ROUTE = '/change-password';
export class PasswordRequiredError extends CanceledError<unknown> {
  readonly needChangePwd = true;
  constructor(message: string) { super(message); }
}
export class ApiError extends Error {
  constructor(message: string, readonly code: number, readonly kind: 'unauthorized' | 'forbidden' | 'business' | 'network') { super(message); this.name = 'ApiError'; }
}
export class StaleSessionError extends CanceledError<unknown> { constructor() { super('Session changed'); } }
export function allowedWhileChanging(method: string | undefined, url: string | undefined): boolean {
  const path = (url ?? '').split(/[?#]/)[0];
  const verb = (method ?? 'GET').toUpperCase();
  return (verb === 'GET' && ['/getInfo', '/getRouters', '/system/user/profile'].includes(path))
    || (verb === 'PUT' && path === '/system/user/profile/updatePwd') || (verb === 'POST' && path === '/logout');
}
export function matchesPattern(pattern: string, value: string): boolean {
  const escaped = pattern.split('*').map(part => Array.from(part).map(char => '.+?^$()[]{}|\\'.includes(char) ? '\\' + char : char).join('')).join('.*');
  return new RegExp('^' + escaped + '$').test(value);
}
export function hasAnyPermission(permissions: readonly string[], requested: readonly string[]): boolean {
  return requested.length === 0 || requested.some(value => permissions.some(p => p === '*:*:*' || matchesPattern(p,value)));
}
export function hasAnyRole(roles: readonly string[], requested: readonly string[]): boolean {
  return requested.length === 0 || roles.includes('admin') || requested.some(value => roles.some(r => matchesPattern(r,value)));
}
export function safeRedirect(value: unknown, fallback = '/index'): string {
  if (typeof value !== 'string') return fallback;
  let decoded: string;
  try { decoded = decodeURIComponent(value); } catch { return fallback; }
  const path = decoded.split(/[?#]/)[0];
  if (!decoded.startsWith('/') || decoded.startsWith('//') || decoded.includes('\\') || (Array.from(decoded).some(char => char.charCodeAt(0) < 32) || path.includes(' ')) || ['/login','/register','/change-password','/auth-redirect','/bind','/session-error'].some(item => path.toLowerCase() === item || path.toLowerCase().startsWith(item + '/'))) return fallback;
  return value;
}
export function safeExternal(value: unknown): string | undefined {
  if (typeof value !== 'string' || value.length > 4096) return undefined;
  try { const url = new URL(value); return ['https:', 'http:'].includes(url.protocol) && !url.username && !url.password ? url.href : undefined; } catch { return undefined; }
}
export function validatePassword(oldPassword: string, value: string, confirmation: string): string | undefined {
  if (!oldPassword || !value || !confirmation) return 'validation.required';
  if (value !== confirmation) return 'validation.passwordMismatch';
  if (value.length < 6 || value.length > 20) return 'validation.passwordLength';
  if (value === oldPassword) return 'validation.passwordSame';
  if (['admin123', '123456'].includes(value)) return 'validation.factoryPassword';
  if ([/[a-z]/, /[A-Z]/, /[0-9]/, /[^a-zA-Z0-9]/].filter(pattern => pattern.test(value)).length < 2) return 'validation.passwordStrength';
  return undefined;
}

/** 注册沿用旧入口5–20位和两类字符规则；强制改密继续采用6–20位。 */
export function validateRegistration(username: string, phone: string, password: string, confirmation: string): string | undefined {
  if (!username || !phone || !password || !confirmation) return 'validation.required';
  if (username.length < 2 || username.length > 20) return 'validation.username';
  if (!/^\d{11}$/.test(phone)) return 'validation.phone';
  if (password !== confirmation) return 'validation.passwordMismatch';
  if (password.length < 5 || password.length > 20) return 'validation.registerPasswordLength';
  if ([/[a-z]/,/[A-Z]/,/[0-9]/,/[^a-zA-Z0-9]/].filter(rule => rule.test(password)).length < 2) return 'validation.passwordStrength';
  return undefined;
}
