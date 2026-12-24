import { isRecord } from '../types';
import { defineStore } from 'pinia';
import type { RouteLocationNormalized } from 'vue-router';
import type { BackendMenu, DictValue, Locale, MenuEntry, StoragePort, User, UserInfo } from '../types';
import { normalizeLocale } from '../lang';
import { TOKEN_KEY, PASSWORD_FLAG } from '../utils/storage';
import { pageCacheName } from '../router/cache';
export const useUserStore = defineStore('user', {
  state: () => ({ token: '', user: null as User | null, roles: [] as string[], permissions: [] as string[], needChangePwd: false, passwordRequiredByServer: false, ready: false, menusReady: false, epoch: 0 }),
  actions: {
    initialize(storage: StoragePort) { this.token = storage.getItem(TOKEN_KEY) ?? ''; this.needChangePwd = !!this.token && storage.getItem(PASSWORD_FLAG) === 'true'; },
    // 本页的会话序号不能感知另一页登录。写共享状态前按当前令牌核对归属。
    ownsStorage(storage: StoragePort) {
      return !!this.token && this.token === storage.getItem(TOKEN_KEY);
    },
    begin(token: string, storage: StoragePort) {
      this.clear(storage);
      this.token = token;
      storage.setItem(TOKEN_KEY, token);
      // 显式登录接管共享令牌，首读前不沿用上一个账号的改密标记。
      if (this.ownsStorage(storage)) storage.removeItem(PASSWORD_FLAG);
    },
    apply(info: UserInfo, storage: StoragePort) {
      this.user = info.user; this.roles = info.roles ?? []; this.permissions = info.permissions ?? [];
      this.needChangePwd = this.passwordRequiredByServer || info.needChangePwd === true; this.ready = true;
      if (this.ownsStorage(storage)) storage.setItem(PASSWORD_FLAG, String(this.needChangePwd));
    },
    requirePassword(storage: StoragePort) {
      this.passwordRequiredByServer = this.needChangePwd = true;
      if (this.ownsStorage(storage)) storage.setItem(PASSWORD_FLAG, 'true');
    },
    clear(storage: StoragePort) {
      // 旧页仍须在本地失效，不能把另一页已接管的登录一并清除。
      if (this.ownsStorage(storage)) {
        storage.removeItem(PASSWORD_FLAG);
        storage.removeItem(TOKEN_KEY);
      }
      this.$reset();
      this.epoch = nextEpoch++;
    },
  },
});
let nextEpoch = 1;
export const useMenuStore = defineStore('menus', {
  state: () => ({ entries: [] as MenuEntry[], deferred: [] as string[], source: [] as BackendMenu[], languages: [] as Array<{ language: string; langName: string }> }),
});
export interface Tag { path: string; fullPath: string; name: string; title?: string; titleKey?: string; affix: boolean; cache: boolean; revision?: number; }
export const useTagsStore = defineStore('tags', {
  state: () => ({ visited: [] as Tag[], revision: 0, navigating: false }),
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
export const defaultTheme = '#486FF2';
const layoutDefaults = {
  dark: false, collapsed: false, topNav: false, showTags: true, moduleTags: false, size: 'default' as 'default' | 'small' | 'large',
  sideTheme: 'auto' as 'auto' | 'theme-dark' | 'theme-light', theme: defaultTheme,
  fixedHeader: true, sidebarLogo: true, dynamicTitle: false,
};
function readLayout(storage: StoragePort, key: string): Record<string, unknown> {
  try {
    const value: unknown = JSON.parse(storage.getItem(key) ?? '{}');
    if (isRecord(value)) return value;
  } catch { /* 单份损坏不影响另一份偏好。 */ }
  return {};
}

export const usePreferencesStore = defineStore('preferences', {
  state: () => ({ language: 'zh-CN' as Locale, ...layoutDefaults }),
  actions: {
    initialize(storage: StoragePort) {
      this.language = normalizeLocale(storage.getItem('language'));
      const current = readLayout(storage, 'fastbee.preferences');
      const legacy = readLayout(storage, 'layout-setting');
      for (const key of ['dark', 'collapsed', 'topNav', 'showTags', 'moduleTags', 'fixedHeader', 'sidebarLogo', 'dynamicTitle'] as const) {
        const previous = key === 'dark' || key === 'collapsed' ? undefined : legacy[key === 'showTags' ? 'tagsView' : key];
        const value = current[key];
        this[key] = typeof value === 'boolean' ? value : typeof previous === 'boolean' ? previous : layoutDefaults[key];
      }
      this.size = current.size === 'small' || current.size === 'large' ? current.size : 'default';
      this.sideTheme = [current.sideTheme, legacy.sideTheme].find((value): value is 'auto' | 'theme-light' | 'theme-dark' =>
        value === 'auto' || value === 'theme-light' || value === 'theme-dark') ?? 'auto';
      this.theme = [current.theme, legacy.theme].find((value): value is string =>
        typeof value === 'string' && /^#[0-9a-f]{6}$/i.test(value)) ?? defaultTheme;
    },
    persist(storage: StoragePort) {
      storage.setItem('language', this.language);
      this.persistLayout(storage);
    },
    persistLayout(storage: StoragePort) {
      const { language: _language, ...layout } = this.$state;
      storage.setItem('fastbee.preferences', JSON.stringify(layout));
    },
    resetLayout(storage: StoragePort) {
      // 保存显式默认值，刷新时不会重新导入旧版设置。
      this.$patch(layoutDefaults);
      this.persistLayout(storage);
    },
  },
});
export const useDictionaryStore = defineStore('dictionary', { state: () => ({ values: {} as Record<string, DictValue[]> }) });
