import type { StoragePort } from '../types';
const VALUE_KEY = 'fastbee.rememberedLogin';
const KEY_KEY = 'fastbee.rememberedLoginKey';
export type RememberedChoice = { key: string; value: string };
const LIFETIME = 30 * 24 * 60 * 60 * 1000;
function encode(bytes: Uint8Array): string { return btoa(String.fromCharCode(...bytes)); }
function decode(value: string): Uint8Array<ArrayBuffer> { return Uint8Array.from(atob(value), char => char.charCodeAt(0)); }
/** 每个浏览器生成独立密钥，避免沿用旧入口硬编码RSA私钥；不存明文密码。 */
export class RememberedLogin {
  constructor(private readonly storage: StoragePort, private readonly cryptoProvider: Crypto = globalThis.crypto) {}
  async save(username: string, password: string, remember: boolean): Promise<void> {
    if (!remember) { this.clear(); return; }
    this.commit(await this.prepare(username, password));
  }
  // 恢复期间仅保留已加密的记录，当前账号通过身份校验后才写入。
  async prepare(username: string, password: string): Promise<RememberedChoice> {
    if (!this.cryptoProvider?.subtle) throw new Error('Web Crypto unavailable');
    const rawKey = this.storage.getItem(KEY_KEY);
    const keyBytes = rawKey ? decode(rawKey) : this.cryptoProvider.getRandomValues(new Uint8Array(32));
    const key = await this.cryptoProvider.subtle.importKey('raw', keyBytes, 'AES-GCM', false, ['encrypt', 'decrypt']);
    const iv = this.cryptoProvider.getRandomValues(new Uint8Array(12));
    const cipher = await this.cryptoProvider.subtle.encrypt({ name: 'AES-GCM', iv }, key, new TextEncoder().encode(password));
    const value = JSON.stringify({ username, cipher: encode(new Uint8Array(cipher)), iv: encode(iv), expires: Date.now() + LIFETIME });
    return { key: encode(keyBytes), value };
  }
  commit(choice: RememberedChoice) {
    this.storage.setItem(KEY_KEY, choice.key);
    this.storage.setItem(VALUE_KEY, choice.value);
  }
  async load(): Promise<{ username: string; password: string } | null> {
    try {
      const raw = this.storage.getItem(VALUE_KEY), storedKey = this.storage.getItem(KEY_KEY);
      if (!raw || !storedKey || !this.cryptoProvider?.subtle) return null;
      const value: unknown = JSON.parse(raw);
      if (typeof value !== 'object' || value === null) return null;
      const entry = value as Record<string, unknown>;
      if (typeof entry.username !== 'string' || typeof entry.cipher !== 'string' || typeof entry.iv !== 'string' || typeof entry.expires !== 'number' || entry.expires <= Date.now()) { this.clear(); return null; }
      const key = await this.cryptoProvider.subtle.importKey('raw', decode(storedKey), 'AES-GCM', false, ['decrypt']);
      const plain = await this.cryptoProvider.subtle.decrypt({ name: 'AES-GCM', iv: decode(entry.iv) }, key, decode(entry.cipher));
      return { username: entry.username, password: new TextDecoder().decode(plain) };
    } catch { this.clear(); return null; }
  }
  clear() { this.storage.removeItem(VALUE_KEY); this.storage.removeItem(KEY_KEY); }
}
