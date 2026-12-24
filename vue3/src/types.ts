export type Locale = 'zh-CN' | 'en-US';
export type Translator = (key: string, params?: Record<string, unknown>) => string;
export type Id = number | string;
export interface StoragePort { getItem(key: string): string | null; setItem(key: string, value: string): void; removeItem(key: string): void; }
export interface ApiResult<T = unknown> { code: number; msg?: string; data?: T; }
export interface PageResult<T> extends ApiResult { rows: T[]; total: number; }
export interface User { userId: Id; userName: string; nickName?: string; avatar?: string; phonenumber?: string; email?: string; sex?: string; createTime?: string; dept?: { deptName?: string }; }
export interface UserInfo extends ApiResult { user: User; roles: string[]; permissions: string[]; needChangePwd: boolean; }
export interface LoginResult extends ApiResult { token: string; needChangePwd?: boolean; }
export interface Credentials { username: string; password: string; code?: string; uuid?: string; bindId?: string; }
export interface Registration extends Credentials { phonenumber: string; confirmPassword: string; }
export interface PasswordInput { oldPassword: string; newPassword: string; }
export interface CaptchaResult extends ApiResult { captchaEnabled?: boolean; img?: string; uuid?: string; }
export interface BackendMenu { path: string; orderNum?: number | string | null; name?: string; component?: string; redirect?: string; hidden?: boolean; alwaysShow?: boolean; query?: string; roles?: string[]; permissions?: string[]; meta?: { title?: string; icon?: string; noCache?: boolean; link?: string; breadcrumb?: boolean; activeMenu?: string }; children?: BackendMenu[]; }
export interface MenuEntry { path: string; orderNum?: number; title?: string; titleKey?: string; icon?: string; external?: string; children?: MenuEntry[]; }
export interface ProfileResult extends ApiResult<User> { roleGroup?: string; postGroup?: string; wxBind?: boolean | string; }
export interface Notice { noticeId: Id; noticeTitle: string; noticeType?: string | number; noticeContent?: string; createTime?: string; }
export interface DeviceSummary { deviceId?: Id; deviceName?: string; serialNumber?: string; longitude?: number | string | null; latitude?: number | string | null; networkAddress?: string; status?: number | string; isShadow?: number | string; productName?: string; firmwareVersion?: number | string; activeTime?: string | null; locationWay?: number | string; }
export interface DeviceStatistics { deviceCount?: number; deviceOnlineCount?: number; monitorCount?: number; productCount?: number; alertCount?: number; functionCount?: number; eventCount?: number; }
export interface ServerInfo { cpu?: { cpuNum?: number; used?: number; sys?: number; free?: number }; mem?: { usage?: number; total?: number; used?: number; free?: number }; sys?: { computerName?: string; computerIp?: string; osName?: string; osArch?: string }; jvm?: { name?: string; version?: string; startTime?: string; runTime?: string; used?: number; total?: number }; sysFiles?: Array<{ dirName?: string; typeName?: string; total?: string; used?: string; free?: string; usage?: number }>; }
export interface WeChatParameters { appid: string; scope: string; redirectUri: string; state: string; }
export interface DictValue { dictLabel: string; dictValue: string; listClass?: string; cssClass?: string; }
export type LoadStatus = 'idle' | 'loading' | 'success' | 'empty' | 'forbidden' | 'error';
export interface Resource<T> { status: LoadStatus; data: T | null; error: string; }
export function isRecord(value: unknown): value is Record<string, unknown> { return typeof value === 'object' && value !== null && !Array.isArray(value); }
export function errorText(error: unknown): string { return error instanceof Error ? error.message : String(error); }
