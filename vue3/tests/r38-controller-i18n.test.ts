import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { test } from 'node:test';
import { createChannelApi } from '../src/api/iot/channel';
import { ApiError } from '../src/utils/security';
import { flush, harness } from './harness';

type Receipt = {
  line: number;
  path: string;
  method: string;
  language: string;
  case: string;
  http: number;
  type: string;
  body: { code: number; msg: string; data?: unknown };
};

// 指定文件时必须命中同一条 play 原回执。独立执行用合成数据检查请求层。
const file = process.env.R38_RECEIPTS;
const report: { cases: Record<string, Receipt> } | undefined = file
  ? JSON.parse(readFileSync(file, 'utf8')) : undefined;
const path = '/sip/player/play/device-38/channel-38';
const scenarios = {
  anonymous: 401, 'no-grant': 403, 'other-tenant': 403, 'other-channel': 403,
  'no-stream': 500, 'no-address': 200, available: 200,
};

for (const language of ['zh-CN', 'en-US'] as const) {
  for (const [scenario, code] of Object.entries(scenarios)) {
    const key = language + '/' + scenario;
    test('R38 播放接口 ' + key, async () => {
      const receipt = report?.cases[key];
      if (report) {
        assert.ok(receipt && receipt.line > 0);
        assert.deepEqual([receipt.method, receipt.path, receipt.language, receipt.case], ['GET', path, language, scenario]);
        assert.deepEqual([receipt.http, receipt.body.code], [200, code]);
        assert.match(receipt.type, /^application\/json/);
      }
      const body = receipt?.body ?? (code === 200
        ? { code, msg: 'success!', data: { streamId: 'fixture-stream' } }
        : { code, msg: 'controlled ' + key });
      const signedIn = scenario !== 'anonymous';
      const f = harness({ token: signedIn ? crypto.randomUUID() : undefined });
      await f.s.setLanguage(language);
      f.handlers.set('GET ' + path, () => ({
        status: receipt?.http ?? 200, body, headers: { 'content-type': receipt?.type ?? 'application/json' },
      }));
      const result: unknown = await createChannelApi(f.s.http).startPlay('device-38', 'channel-38')
        .catch((error: unknown) => error);
      await flush();
      assert.equal(f.calls.length, 1);
      const call = f.calls[0]!;
      assert.equal(call.url, path);
      assert.equal(call.method, 'get');
      assert.equal(call.headers.get('language'), language);
      assert.equal(call.headers.has('Authorization'), signedIn);
      const expected = code === 401 ? f.s.t('request.unauthorized')
        : code === 403 ? f.s.t('request.forbidden') : body.msg;
      if (code === 200) {
        assert.deepEqual(result, body);
        assert.equal(body.msg, 'success!');
        assert.ok(body.data);
      } else {
        assert.ok(result instanceof ApiError);
        assert.equal(result.code, code);
        assert.equal(result.kind, code === 401 ? 'unauthorized' : code === 403 ? 'forbidden' : 'business');
        assert.equal(result.message, expected);
      }
      // 无本地会话的 401 仅拒绝，403 和业务错误各提示一次。
      assert.deepEqual(f.warnings, []);
      assert.deepEqual(f.errors, code === 403 || code === 500 ? [expected] : []);
      console.log('R38-VUE ' + JSON.stringify({
        key, source: receipt ? 'MockMvc' : 'synthetic', line: receipt?.line, path,
        language: call.headers.get('language'), authorizedHeader: call.headers.has('Authorization'),
        code, rejected: result instanceof ApiError, message: expected, alerts: f.errors,
      }));
      if (receipt && code === 500) {
        assert.equal(expected, language === 'zh-CN' ? '视频流暂不可用' : 'The video stream is temporarily unavailable.');
      }
    });
  }
}
