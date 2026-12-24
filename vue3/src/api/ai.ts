import type { HttpClient } from '../utils/request';
import type { Services } from '../core/services';
import { hasAnyPermission } from '../utils/security';

export interface Provider {
  providerId: string; code: string; name: string; adapter: 'OPENAI' | 'DASHSCOPE';
  endpoint: string; enabled: boolean; configured: boolean;
}
export interface Model {
  modelId: string; providerId: string; code: string; name: string; contextLength: number;
  maxTokens: number; temperature: number; topP: number; enabled: boolean; defaultModel: boolean;
}
export interface Session {
  sessionId: string; title: string; status: string; turnNo: number; lastMessageAt: string;
}
export interface Entry {
  messageId: string; turnNo: number; role: 'user' | 'assistant'; content: string; status: string;
  providerCode: string; modelCode: string; errorCode?: string; elapsedMs?: number;
  inputTokens?: number; outputTokens?: number; createdAt: string;
}
export const states = ['RUNNING', 'SUCCESS', 'FAILED', 'CANCELLED', 'TIMEOUT', 'UNKNOWN'] as const;
export type ChatState = typeof states[number];
const errors = ['TIMEOUT', 'CANCELLED', 'UNKNOWN', 'FAILED', 'INVALID', 'KEY', 'MISSING', 'CONFLICT',
  'REFERENCED', 'BUSY', 'RATE', 'REPLAY', 'NO_DEFAULT', 'DISABLED', 'CONTEXT', 'STORAGE'] as const;
export type ChatError = typeof errors[number];

// 服务端状态和脱敏错误码分别校验，未知值不参与翻译键拼接，也不能被当成成功。
export function chatState(value: unknown): ChatState {
  return states.find(state => state === value) ?? 'UNKNOWN';
}
export function chatError(value: unknown): ChatError {
  return errors.find(code => code === value) ?? 'UNKNOWN';
}

export function aiAccess(s: Services) {
  return (permission: string) => !!s.user.token && !s.user.needChangePwd &&
    hasAnyPermission(s.user.permissions, ['ai:' + permission]);
}
export function createAiApi(http: HttpClient) {
  async function get<T>(url: string, params?: Record<string, unknown>): Promise<T> {
    const result = await http.request<{data:T}>({ url: '/ai/' + url, method: 'GET', params });
    return result.data;
  }
  function catalog<T>(name: string) {
    return {
      list: () => get<T[]>(name + '/list'),
      read: (id: string) => get<T>(name + '/' + encodeURIComponent(id)),
      save: (id: string, data: object) => http.request({
        url: '/ai/' + name + (id ? '/' + encodeURIComponent(id) : ''), method: id ? 'PUT' : 'POST', data,
      }),
      remove: (id: string) => http.request({url: '/ai/' + name + '/' + encodeURIComponent(id), method:'DELETE'}),
    };
  }
  return {
    provider: catalog<Provider>('provider'),
    model: catalog<Model>('model'),
    async records(pageNum: number, title = '', status = '') {
      const result = await get<{rows: Session[]; total:number}>('chatRecord/list', {pageNum, pageSize: 15, title, status});
      return {...result, rows:result.rows.map(row => ({...row, status:chatState(row.status)}))};
    },
    async messages(id: string) {
      const rows = await get<Entry[]>('chatRecord/' + encodeURIComponent(id));
      return rows.map(row => ({...row, status:chatState(row.status),
        errorCode:row.errorCode == null ? undefined : chatError(row.errorCode)}));
    },
    removeRecord: (id: string) => http.request({url:'/ai/chatRecord/' + encodeURIComponent(id), method:'DELETE'}),
  };
}
