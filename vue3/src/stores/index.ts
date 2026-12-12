import { defineStore } from 'pinia';
import type { RouteLocationNormalized } from 'vue-router';
import type { BackendMenu, DictValue, Locale, MenuEntry, StoragePort, User, UserInfo } from '../types';
import { normalizeLocale } from '../lang';
import { TOKEN_KEY, PASSWORD_FLAG } from '../utils/storage';
import { pageCacheName } from '../router/cache';
export const useUserStore = defineStore('user', {
  state: () => ({ token: '', user: null as User | null, roles: [] as string[], permissions: [] as string[], needChangePwd: false, ready: false, menusReady: false, epoch: 0 }),
  actions: {
    initialize(storage: StoragePort) { this.token = storage.getItem(TOKEN_KEY) ?? ''; this.needChangePwd = !!this.token && storage.getItem(PASSWORD_FLAG) === 'true'; },
    begin(token: string, storage: StoragePort) { this.clear(storage); this.token = token; storage.setItem(TOKEN_KEY, token); },
    apply(info: UserInfo, storage: StoragePort) {
      this.user = info.user; this.roles = info.roles ?? []; this.permissions = info.permissions ?? [];
      this.needChangePwd = info.needChangePwd === true; this.ready = true;
      storage.setItem(PASSWORD_FLAG, String(this.needChangePwd));
    },
    requirePassword(storage: StoragePort) { this.needChangePwd = true; storage.setItem(PASSWORD_FLAG, 'true'); },
    clear(storage: StoragePort) { this.$reset(); this.epoch = nextEpoch++; storage.removeItem(TOKEN_KEY); storage.removeItem(PASSWORD_FLAG); },
  },
});
let nextEpoch = 1;
export const useMenuStore = defineStore('menus', {
  state: () => ({ entries: [] as MenuEntry[], deferred: [] as string[], source: [] as BackendMenu[], languages: [] as Array<{ language: string; langName: string }> }),
});
export interface Tag { path: string; fullPath: string; name: string; title?: string; titleKey?: string; affix: boolean; cache: boolean; revision?: number; }
export const useTagsStore = defineStore('tags', {
  state: () => ({ visited: [] as Tag[], revision: 0 }),
  getters: { cached: state => state.visited.filter(v => v.cache).map(v => pageCacheName(v.path, v.revision)) },
  actions: {
    add(route: RouteLocationNormalized) {
      if (!route.meta.business || route.meta.noTag) return;
      const item: Tag = { path: route.path, fullPath: route.fullPath, name: String(route.name ?? ''), title: String(route.meta.title ?? ''), titleKey: route.meta.titleKey as string | undefined, affix: route.meta.affix === true, cache: route.meta.noCache !== true };
      const index = this.visited.findIndex(v => v.path === item.path);
      if (index < 0) this.visited.push(item); else this.visited[index] = { ...item, revision: this.visited[index]!.revision };
    },
    refresh(path: string) {
      const tag = this.visited.find(v => v.path === path);
      if (tag) tag.revision = (tag.revision ?? 0) + 1;
    },
    closeOthers(path: string) { this.visited = this.visited.filter(v => v.affix || v.path === path); },
    closeAll() { this.visited = this.visited.filter(v => v.affix); },
    close(path: string) { this.visited = this.visited.filter(v => v.affix || v.path !== path); },
    clear() { this.visited = []; this.revision++; },
  },
});
export const usePreferencesStore = defineStore('preferences', {
  state: () => ({ language: 'zh-CN' as Locale, dark: false, collapsed: false, topNav: false, showTags: true, size: 'default' as 'default' | 'small' | 'large' }),
  actions: {
    initialize(storage: StoragePort) {
      this.language = normalizeLocale(storage.getItem('language'));
      try { const p = JSON.parse(storage.getItem('fastbee.preferences') ?? '{}') as Record<string, unknown>; this.dark = p.dark === true; this.collapsed = p.collapsed === true; this.topNav = p.topNav === true; this.showTags = p.showTags !== false; this.size = p.size === 'small' || p.size === 'large' ? p.size : 'default'; } catch { /* 无效偏好安全回退。 */ }
    },
    persist(storage: StoragePort) { storage.setItem('language', this.language); storage.setItem('fastbee.preferences', JSON.stringify({ dark: this.dark, collapsed: this.collapsed, topNav: this.topNav, showTags: this.showTags, size: this.size })); },
  },
});
export const useDictionaryStore = defineStore('dictionary', { state: () => ({ values: {} as Record<string, DictValue[]> }) });
