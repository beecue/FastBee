// 对照 R26 的 MockMvc 与 H2 回执。中文同结构提示取自服务端 messages_zh_CN.properties。
export const preferenceReplies = {
  'zh-CN': {
    save: { code: 500, data: null, msg: '偏好保存失败，请稍后重试。' },
    session: { code: 500, data: null, msg: '偏好已保存，当前登录语言未同步，请重试。' },
    conflict: { code: 409, data: null, msg: '当前用户存在多条偏好记录，请联系管理员核对。' },
    same: { code: 0, data: 0, msg: '偏好已是当前值。' },
  },
  'en-US': {
    save: { code: 500, data: null, msg: 'Could not save preferences. Try again later.' },
    session: { code: 500, data: null, msg: 'Preferences were saved but the current session language was not synced. Try again.' },
    conflict: { code: 409, data: null, msg: 'Multiple preference records were found. Contact your administrator.' },
    same: { code: 0, data: 0, msg: 'Preferences are already up to date.' },
  },
};
export const preferencesPath = 'POST /app/preferences/addOrUpdate';
