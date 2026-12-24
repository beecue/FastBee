import type { InjectionKey, Ref } from 'vue';

// 只在当前登录布局中通知记录变化。消息正文和未发送草稿留在各自的视图内。
export interface ChatChange {
  sessionId: string;
  removed?: boolean;
}
export const chatChange: InjectionKey<Ref<ChatChange | undefined>> = Symbol('chatChange');
