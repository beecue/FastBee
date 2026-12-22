import type { Entity } from '../types/admin';
import type { HttpClient } from '../utils/request';
import type { ApiResult, BackendMenu, CaptchaResult, Credentials, DeviceStatistics, DeviceSummary, DictValue, LoginResult, Notice, PageResult, PasswordInput, ProfileResult, Registration, ServerInfo, User, UserInfo, WeChatParameters } from '../types';
export function createApi(http: HttpClient) {
  const get = <T>(url: string, params?: Record<string, unknown>, anonymous = false) => http.request<T>({ url, method: 'GET', params, anonymous });
  return {
    login: (data: Credentials, signal?: AbortSignal) => http.request<LoginResult>({ url: '/login', method: 'POST', data, anonymous: true, signal, silent: !!signal }),
    captcha: (signal?: AbortSignal) => http.request<CaptchaResult>({ url: '/captchaImage', method: 'GET', anonymous: true, signal, silent: !!signal }),
    info: (signal?: AbortSignal) => http.request<UserInfo>({ url: '/getInfo', method: 'GET', signal, silent: !!signal }),
    menus: (signal?: AbortSignal) => http.request<ApiResult<BackendMenu[]>>({ url: '/getRouters', method: 'GET', signal, silent: !!signal }),
    logout: () => http.request<ApiResult>({ url: '/logout', method: 'POST', silent: true }),
    register: (data: Registration, signal?: AbortSignal) => http.request<ApiResult>({ url: '/iot/tool/register', method: 'POST', data, anonymous: true, signal, silent: !!signal }),
    bindRegister: (data: Registration, signal?: AbortSignal) => http.request<ApiResult>({ url: '/auth/bind/register', method: 'POST', data, anonymous: true, signal, silent: !!signal }),
    checkBind: (id: string, signal?: AbortSignal) => http.request<ApiResult & { bindAccount?: boolean }>({ url: `/auth/checkBindId/${encodeURIComponent(id)}`, method: 'GET', anonymous: true, signal, silent: !!signal }),
    loginError: (id: string, signal?: AbortSignal) => http.request<ApiResult>({ url: `/auth/getErrorMsg/${encodeURIComponent(id)}`, method: 'GET', anonymous: true, signal, silent: !!signal }),
    socialLogin: (id: string, signal?: AbortSignal) => http.request<LoginResult>({ url: `/auth/login/${encodeURIComponent(id)}`, method: 'GET', anonymous: true, signal, silent: !!signal }),
    bindLogin: (data: Credentials, signal?: AbortSignal) => http.request<LoginResult>({ url: '/auth/bind/login', method: 'POST', data, anonymous: true, signal, silent: !!signal }),
    smsLoginCode: (phoneNumber: string) => get<ApiResult>('/notify/smsLoginCaptcha', { phoneNumber }, true),
    smsLogin: (data: Record<string, unknown>) => http.request<LoginResult>({ url: '/auth/sms/login', method: 'POST', data, anonymous: true }),
    forgotCode: (phoneNumber: string) => get<ApiResult>('/notify/smsForgetPassword', { phoneNumber }, true),
    resetForgotten: (data: Record<string, unknown>) => http.request<ApiResult>({ url: '/system/user/forgetPwdReset', method: 'PUT', data, anonymous: true }),
    profile: () => get<ProfileResult>('/system/user/profile'),
    updateProfile: (data: Pick<User, 'nickName' | 'phonenumber' | 'email' | 'sex'>, signal?: AbortSignal) => http.request<ApiResult>({ url: '/system/user/profile', method: 'PUT', data, signal, silent: !!signal }),
    password: (data: PasswordInput) => http.request<ApiResult>({ url: '/system/user/profile/updatePwd', method: 'PUT', data }),
    avatar: (data: FormData) => http.request<ApiResult & { imgUrl: string }>({ url: '/system/user/profile/avatar', method: 'POST', data }),
    weChatParameters: () => get<ApiResult<WeChatParameters>>('/wechat/getWxBindQr'),
    unbindWeChat: (data: { password: string; verifyType: number; userPhone: string; smsCode: string }) => http.request<ApiResult>({ url: '/wechat/cancelBind', method: 'POST', data }),
    bindingMessage: (wxBindMsgId: string, signal?: AbortSignal) => http.request<ApiResult>({
      url: '/wechat/getWxBindMsg', method: 'GET', params: { wxBindMsgId }, signal, silent: true,
    }),
    statistics: () => get<ApiResult<DeviceStatistics>>('/iot/device/statistic'),
    // 设备上报与功能下发属于两套日志，分页参数和读取权限不同。
    deviceLogs: (pageNum: number, pageSize: number) => get<PageResult<Entity>>('/iot/deviceLog/list', { pageNum, pageSize }),
    devices: () => get<PageResult<DeviceSummary>>('/iot/device/all'),
    notices: (params: Record<string, unknown> = { pageNum: 1, pageSize: 6 }) => get<PageResult<Notice>>('/system/notice/list', params),
    notice: (id: string | number) => get<ApiResult<Notice>>(`/system/notice/${encodeURIComponent(String(id))}`),
    server: () => get<ApiResult<ServerInfo>>('/monitor/server'),
    dictionary: (type: string) => get<ApiResult<DictValue[]>>(`/system/dict/data/type/${encodeURIComponent(type)}`),
    languages: () => get<PageResult<{ language: string; langName: string }>>('/app/language/list'),
  };
}
export type Api = ReturnType<typeof createApi>;
