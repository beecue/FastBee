import type { Services } from './services';
import { aiAccess, chatError, type ChatError, type ChatState } from '../api/ai';
import { isRecord } from '../types';

export type Ask = {requestId: string; sessionId?: string; message: string; modelId?: string};
export interface Observer {
  start(session: string): void;
  delta(text: string): void;
}

export function requestId(): string {
  // 局域网 HTTP 页面也可用 getRandomValues。
  const bytes = crypto.getRandomValues(new Uint8Array(16));
  bytes[6] = (bytes[6] & 15) | 64;
  bytes[8] = (bytes[8] & 63) | 128;
  return Array.from(bytes, (b, i) => ([4, 6, 8, 10].includes(i) ? '-' : '') + b.toString(16).padStart(2, '0')).join('');
}

// 服务端生成时限最大 120 秒，另留建流与提交时间。已收完整终态只短暂检查重复帧。
const requestLimitMs = 135_000;
const closeGraceMs = 250;

export class StreamFault extends Error {
  readonly status: ChatState;
  constructor(readonly code: ChatError = 'UNKNOWN', message = '') {
    super(message);
    this.status = code === 'TIMEOUT' || code === 'CANCELLED' || code === 'UNKNOWN' ? code : 'FAILED';
  }
}
const uuid = /^[a-f0-9]{8}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{12}$/;

// 支持分片的 UTF-8 与 CRLF。连接关闭本身不构成成功终态。
export async function consume(stream: ReadableStream<Uint8Array>, ask: Ask, observer: Observer,
                              signal: AbortSignal, onFinished?: () => void) {
  const reader = stream.getReader(), decoder = new TextDecoder('utf-8', {fatal:true});
  let stage = 0, session = ask.sessionId, messageId = '', buffer = '', length = 0;
  const invalid = () => new StreamFault();
  let closeTimer: ReturnType<typeof setTimeout> | undefined;
  // 即使底层传输不响应 abort，取消读取也能唤醒挂起的 read。无需等待上游确认关闭。
  const cancel = () => { void reader.cancel().catch(() => undefined); };
  signal.addEventListener('abort', cancel, {once:true});
  function frame(raw: string) {
    const data = raw.split(/\r?\n/).filter(line => line.startsWith('data:')).map(line => line.slice(5)).join('\n');
    if (!data) return;
    const item: unknown = JSON.parse(data);
    if (!isRecord(item) || item.runId !== ask.requestId || typeof item.threadId !== 'string' || !uuid.test(item.threadId)
        || typeof item.messageId !== 'string' || !/^\d+$/.test(item.messageId) || (session && session !== item.threadId)
        || (messageId && messageId !== item.messageId) || stage === 4) throw invalid();
    if (item.type === 'RUN_ERROR') {
      if (stage === 0) throw invalid();
      throw new StreamFault(chatError(item.code));
    }
    if (stage === 0 && item.type === 'RUN_STARTED') {
      session = item.threadId;
      messageId = item.messageId;
      observer.start(session);
      stage = 1;
    } else if (stage === 1 && item.type === 'TEXT_MESSAGE_START' && item.role === 'assistant') stage = 2;
    else if (stage === 2 && item.type === 'TEXT_MESSAGE_CONTENT' && typeof item.delta === 'string' && item.delta) {
      length += item.delta.length;
      if (length > 262144) throw invalid();
      observer.delta(item.delta);
    } else if (stage === 2 && item.type === 'TEXT_MESSAGE_END' && length > 0) stage = 3;
    else if (stage === 3 && item.type === 'RUN_FINISHED') {
      stage = 4;
      // 已收到完整结果，剩下的重复帧检查不能把成功误判为生成超时。
      onFinished?.();
      closeTimer = setTimeout(cancel, closeGraceMs);
    }
    else throw invalid();
  }
  try {
    signal.throwIfAborted();
    while (true) {
      const part = await reader.read();
      signal.throwIfAborted();
      buffer += decoder.decode(part.value, {stream:!part.done});
      const frames = buffer.split(/\r?\n\r?\n/);
      buffer = frames.pop() ?? '';
      if (buffer.length > 1048576) throw invalid();
      for (const body of frames) {
        signal.throwIfAborted();
        frame(body);
      }
      if (part.done) break;
    }
    if (stage !== 4 || buffer.trim()) throw invalid();
  } finally {
    clearTimeout(closeTimer);
    signal.removeEventListener('abort', cancel);
    cancel();
    reader.releaseLock();
  }
}

export async function sendStream(s: Services, ask: Ask, observer: Observer, signal: AbortSignal) {
  const token = s.user.token, epoch = s.user.epoch;
  const can = aiAccess(s);
  if (!can('chat:add') || (ask.modelId !== undefined && !can('model:list'))) {
    throw new StreamFault('FAILED', s.t('request.forbidden'));
  }
  signal.throwIfAborted();
  const request = new AbortController();
  const stop = () => request.abort(new StreamFault('CANCELLED'));
  signal.addEventListener('abort', stop, {once:true});
  const timer = setTimeout(() => request.abort(new StreamFault('TIMEOUT')), requestLimitMs);
  // fetch 尚未返回响应头或拒绝体只返回一半时，也要让页面能结束等待。迟到的结果不得触发会话操作。
  const stopped = new Promise<never>((_, reject) => {
    request.signal.addEventListener('abort', () => reject(request.signal.reason), {once:true});
  });
  try {
    const open = async () => fetch(s.http.baseURL.replace(/\/$/, '') + '/ai/chat/send/stream', {
      method:'POST', signal:request.signal, cache:'no-store', redirect:'error',
      headers: {Authorization:'Bearer ' + token, language:s.preferences.language,
        'X-Fastbee-AI-Protocol':'agui-v1', 'Content-Type':'application/json', Accept:'text/event-stream, application/json'},
      body: JSON.stringify({requestId:ask.requestId, sessionId:ask.sessionId, message:ask.message, modelId:ask.modelId}),
    });
    const res = await Promise.race([stopped, open()]);
    request.signal.throwIfAborted();
    const content = res.headers.get('content-type')?.split(';')[0].trim().toLowerCase();
    if (!res.ok || content !== 'text/event-stream' || !res.body) {
      const error: unknown = content === 'application/json' ? await Promise.race([stopped, res.json()]) : {};
      const body = isRecord(error) ? error : {};
      request.signal.throwIfAborted();
      const expired = res.status === 401 || body.code === 401;
      if (token === s.user.token && epoch === s.user.epoch) {
        if (expired) await Promise.race([stopped, s.unauthorized()]);
        else if (body.needChangePwd === true) await Promise.race([stopped, s.passwordRequired()]);
      }
      if (expired) throw new StreamFault('FAILED', s.t('request.unauthorized'));
      if (res.status === 403 || body.code === 403 || body.needChangePwd === true)
        throw new StreamFault('FAILED', s.t('request.forbidden'));
      throw new StreamFault(chatError(body.errorCode));
    }
    await consume(res.body, ask, observer, request.signal, () => clearTimeout(timer));
  } finally {
    clearTimeout(timer);
    signal.removeEventListener('abort', stop);
    request.abort();
  }
}
