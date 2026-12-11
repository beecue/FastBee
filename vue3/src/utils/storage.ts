import type { StoragePort } from '../types';
export const TOKEN_KEY = 'Admin-Token';
export const PASSWORD_FLAG = 'fastbee.needChangePwd';
export class MemoryStorage implements StoragePort {
  private readonly values = new Map<string, string>();
  getItem(key: string) { return this.values.get(key) ?? null; }
  setItem(key: string, value: string) { this.values.set(key, value); }
  removeItem(key: string) { this.values.delete(key); }
}
/** 与旧入口/OpenAPI保持Admin-Token会话Cookie；其他偏好使用本地存储。 */
export class BrowserStorage implements StoragePort {
  private readonly fallback = new MemoryStorage();
  getItem(key: string): string | null {
    if (typeof window === 'undefined') return this.fallback.getItem(key);
    if (key === TOKEN_KEY) {
      const value = document.cookie.split('; ').find(v => v.startsWith(`${TOKEN_KEY}=`))?.slice(TOKEN_KEY.length + 1);
      if (!value) return null;
      try { return decodeURIComponent(value); } catch { return null; }
    }
    try { return window.localStorage.getItem(key); } catch { return this.fallback.getItem(key); }
  }
  setItem(key: string, value: string) {
    if (typeof window === 'undefined') { this.fallback.setItem(key, value); return; }
    if (key === TOKEN_KEY) {
      document.cookie = `${TOKEN_KEY}=${encodeURIComponent(value)}; Path=/; SameSite=Lax${location.protocol === 'https:' ? '; Secure' : ''}`;
      return;
    }
    try { window.localStorage.setItem(key, value); } catch { this.fallback.setItem(key, value); }
  }
  removeItem(key: string) {
    this.fallback.removeItem(key);
    if (typeof window === 'undefined') return;
    if (key === TOKEN_KEY) { document.cookie = `${TOKEN_KEY}=; Max-Age=0; Path=/; SameSite=Lax`; return; }
    try { window.localStorage.removeItem(key); } catch { /* 禁用持久存储时当前内存会话仍可用。 */ }
  }
}
