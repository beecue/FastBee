import type { Entity } from '../types/admin';
import type { HttpClient } from '../utils/request';
import type { ApiResult, BackendMenu, CaptchaResult, Credentials, DeviceStatistics, DeviceSummary, DictValue, LoginResult, Notice, PageResult, PasswordInput, ProfileResult, Registration, ServerInfo, User, UserInfo, WeChatParameters } from '../types';
export function createApi(http: HttpClient) {
  const get = <T>(url: string, params?: Record<string, unknown>, anonymous = false) => http.request<T>({ url, method: 'GET', params, anonymous });
  return {
    login: (data: Credentials) => http.request<LoginResult>({ url: '/login', method: 'POST', data, anonymous: true }),
    captcha: () => get<CaptchaResult>('/captchaImage', undefined, true),
    info: () => get<UserInfo>('/getInfo'),
    menus: (signal?: AbortSignal) => http.request<ApiResult<BackendMenu[]>>({ url: '/getRouters', method: 'GET', signal, silent: !!signal }),
    logout: () => http.request<ApiResult>({ url: '/logout', method: 'POST', silent: true }),
    register: (data: Registration) => http.request<ApiResult>({ url: '/iot/tool/register', method: 'POST', data, anonymous: true }),
    bindRegister: (data: Registration) => http.request<ApiResult>({ url: '/auth/bind/register', method: 'POST', data, anonymous: true }),
    checkBind: (id: string) => get<ApiResult & { bindAccount?: boolean }>(`/auth/checkBindId/${encodeURIComponent(id)}`, undefined, true),
    loginError: (id: string) => get<ApiResult>(`/auth/getErrorMsg/${encodeURIComponent(id)}`, undefined, true),
    socialLogin: (id: string) => get<LoginResult>(`/auth/login/${encodeURIComponent(id)}`, undefined, true),
    bindLogin: (data: Credentials) => http.request<LoginResult>({ url: '/auth/bind/login', method: 'POST', data, anonymous: true }),
    smsLoginCode: (phoneNumber: string) => get<ApiResult>('/notify/smsLoginCaptcha', { phoneNumber }, true),
    smsLogin: (data: Record<string, unknown>) => http.request<LoginResult>({ url: '/auth/sms/login', method: 'POST', data, anonymous: true }),
    forgotCode: (phoneNumber: string) => get<ApiResult>('/notify/smsForgetPassword', { phoneNumber }, true),
    resetForgotten: (data: Record<string, unknown>) => http.request<ApiResult>({ url: '/system/user/forgetPwdReset', method: 'PUT', data, anonymous: true }),
    profile: () => get<ProfileResult>('/system/user/profile'),
    updateProfile: (data: Pick<User, 'nickName' | 'phonenumber' | 'email' | 'sex'>) => http.request<ApiResult>({ url: '/system/user/profile', method: 'PUT', data }),
    password: (data: PasswordInput) => http.request<ApiResult>({ url: '/system/user/profile/updatePwd', method: 'PUT', data }),
    avatar: (data: FormData) => http.request<ApiResult & { imgUrl: string }>({ url: '/system/user/profile/avatar', method: 'POST', data }),
    weChatParameters: () => get<ApiResult<WeChatParameters>>('/wechat/getWxBindQr'),
    unbindWeChat: (data: { password: string; verifyType: number; userPhone: string; smsCode: string }) => http.request<ApiResult>({ url: '/wechat/cancelBind', method: 'POST', data }),
    bindingMessage: (wxBindMsgId: string) => get<ApiResult>('/wechat/getWxBindMsg', { wxBindMsgId }),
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
