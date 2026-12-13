import axios, { AxiosHeaders } from 'axios';
import type { AxiosAdapter, AxiosRequestConfig, InternalAxiosRequestConfig } from 'axios';
import type { Locale, Translator } from '../types';
import { isRecord } from '../types';
import { ApiError, PasswordRequiredError, allowedWhileChanging } from './security';
import { normalizeLocale } from '../lang';

/** HTTP 成功且返回结构完整的 CommonResult 业务错误。与网关错误、异常对象分开。 */
export class CommonResultError extends ApiError {}

export interface RequestConfig extends AxiosRequestConfig {
  anonymous?: boolean;
  silent?: boolean;
  sessionToken?: string;
  /** 仅由返回 CommonResult 的工厂声明。分页、AjaxResult 和文件保持原契约。 */
  commonResult?: boolean;
}
interface InternalConfig extends InternalAxiosRequestConfig { anonymous?: boolean; silent?: boolean; sessionToken?: string; }
export interface HttpHooks {
  token(): string; language(): Locale; requiresPassword(): boolean;
  passwordRequired(): Promise<void> | void; unauthorized(): Promise<void> | void;
  error(message: string): void; loading(): { close(): void }; save(blob: Blob, name: string): Promise<void> | void;
}
export function serializeParams(params: Record<string, unknown>): string {
  const result = new URLSearchParams();
  const add = (key: string, value: unknown) => {
    if (value === undefined || value === null || value === '') return;
    if (Array.isArray(value)) { value.forEach((item, i) => add(`${key}[${i}]`, item)); return; }
    if (isRecord(value)) { Object.entries(value).forEach(([child, item]) => add(`${key}[${child}]`, item)); return; }
    result.append(key, String(value));
  };
  Object.entries(params).forEach(([key, value]) => add(key, value));
  return result.toString();
}
export function createHttpClient(baseURL: string, hooks: HttpHooks, t: Translator, adapter?: AxiosAdapter) {
  const transport = axios.create({ baseURL, timeout: 20000, adapter, paramsSerializer: { serialize: serializeParams } });
  transport.interceptors.request.use(config => {
    const request = config as InternalConfig;
    const token = hooks.token();
    if (!request.url?.startsWith('/') || request.url.startsWith('//') || request.url.includes(String.fromCharCode(92))) throw new ApiError(t('request.failed'), 400, 'business');
    if (!request.anonymous && token && hooks.requiresPassword() && !allowedWhileChanging(request.method, request.url)) {
      void hooks.passwordRequired(); throw new PasswordRequiredError(t('auth.changeRequired'));
    }
    request.sessionToken = request.anonymous ? '' : token;
    request.headers = AxiosHeaders.from(request.headers);
    request.headers.set('language', normalizeLocale(hooks.language()));
    if (request.sessionToken) request.headers.set('Authorization', `Bearer ${request.sessionToken}`);
    else request.headers.delete('Authorization');
    if (typeof FormData !== 'undefined' && request.data instanceof FormData) request.headers.set('Content-Type', false);
    return request;
  });
  const businessError = (data: unknown, status: number, config: RequestConfig): never => {
    const body = isRecord(data) ? data : {};
    const code = status >= 400 ? status : typeof body.code === 'number' ? body.code : status;
    const current = !config.anonymous && !!config.sessionToken && config.sessionToken === hooks.token();
    if ((status === 403 || code === 403) && body.needChangePwd === true && current) {
      void hooks.passwordRequired(); throw new PasswordRequiredError(t('auth.changeRequired'));
    }
    if (status === 401 || code === 401) {
      if (current) void hooks.unauthorized();
      const error = new ApiError(t('request.unauthorized'), 401, 'unauthorized');
      if (config.anonymous && !config.silent) hooks.error(typeof body.msg === 'string' ? body.msg : error.message);
      throw error;
    }
    const message = code === 403 ? t('request.forbidden') : typeof body.msg === 'string' && body.msg ? body.msg : t('request.failed');
    if (!config.silent) hooks.error(message);
    const Fault = config.commonResult && status === 200 && typeof body.code === 'number' &&
      body.data === null && typeof body.msg === 'string' && body.msg.trim() ? CommonResultError : ApiError;
    throw new Fault(message, code, code === 403 ? 'forbidden' : 'business');
  };
  async function request<T>(config: RequestConfig): Promise<T> {
    try {
      const response = await transport.request<unknown>(config);
      let data = response.data;
      const responseConfig = response.config as RequestConfig;
      if (data instanceof Blob && (data.type.includes('json') || String(response.headers['content-type'] ?? '').includes('json'))) {
        try { data = JSON.parse(await data.text()) as unknown; } catch { throw new ApiError(t('request.invalidDownload'), 500, 'business'); }
      }
      if (config.commonResult) {
        if (response.status < 200 || response.status >= 300 || !isRecord(data) || (data.code !== 0 && data.code !== 200)) {
          businessError(data, response.status, responseConfig);
        }
      } else if (isRecord(data) && typeof data.code === 'number' && data.code !== 200) {
        businessError(data, response.status, responseConfig);
      }
      if (config.responseType === 'blob' && !(data instanceof Blob)) {
        if (!config.silent) hooks.error(t('request.invalidDownload'));
        throw new ApiError(t('request.invalidDownload'), 500, 'business');
      }
      return data as T;
    } catch (error) {
      if (axios.isCancel(error) || error instanceof ApiError) throw error;
      if (axios.isAxiosError(error) && error.response) {
        let data: unknown = error.response.data;
        if (data instanceof Blob) { try { data = JSON.parse(await data.text()) as unknown; } catch { data = undefined; } }
        businessError(data, error.response.status, (error.config ?? config) as RequestConfig);
      }
      const message = t('request.network');
      if (!config.silent) hooks.error(message);
      throw new ApiError(message, 0, 'network');
    }
  }
  async function download(url: string, params: Record<string, unknown>, filename: string): Promise<void> {
    const loading = hooks.loading();
    try {
      const blob = await request<Blob>({ url, method: 'POST', data: serializeParams(params), responseType: 'blob', headers: { 'Content-Type': 'application/x-www-form-urlencoded' } });
      if (blob.size === 0) { hooks.error(t('request.invalidDownload')); throw new ApiError(t('request.invalidDownload'), 500, 'business'); }
      await hooks.save(blob, Array.from(filename).map(char => char.charCodeAt(0) < 32 || char === '/' || char === String.fromCharCode(92) ? '_' : char).join(''));
    } finally { loading.close(); }
  }
  return { request, download, transport, baseURL };
}
export type HttpClient = ReturnType<typeof createHttpClient>;
