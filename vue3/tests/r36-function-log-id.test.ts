import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { test } from 'node:test';
import { createFunctionLogApi } from '../src/api/iot/functionLog';
import { ApiError } from '../src/utils/security';
import { harness } from './harness';

type Receipt = {
  line: number;
  method: string;
  path: string;
  lang: string;
  input: string[];
  http: number;
  type: string;
  body: { code: number; msg: string };
};

// 联合验证读取同一批 MockMvc 响应。单独运行用合成消息检查透传，不模拟后端翻译。
const report: { cases: Record<string, Receipt> } | undefined = process.env.R36_RECEIPTS
  ? JSON.parse(readFileSync(process.env.R36_RECEIPTS, 'utf8')) : undefined;
const samples = {
  invalid: 'bad-id',
  high: '9223372036854775808',
  low: '-9223372036854775809',
  denied: 'bad-id',
};
const filename = 'function-log.xlsx';

for (const lang of ['zh-CN', 'en-US'] as const) {
  for (const method of ['GET', 'POST'] as const) {
    const download = method === 'POST';
    const path = download ? '/iot/log/export' : '/iot/log/list';
    for (const [kind, deviceId] of Object.entries(samples)) {
      const key = [method, lang, kind].join('/');
      test('R36 服务日志错误 ' + key, async () => {
        const f = harness({ token: crypto.randomUUID() });
        await f.s.setLanguage(lang);
        const denied = kind === 'denied';
        const code = denied ? 403 : 500;
        const receipt = report?.cases[key];
        if (report) {
          assert.ok(receipt && receipt.line > 0);
          assert.equal(receipt.method, method);
          assert.equal(receipt.path, path);
          assert.equal(receipt.lang, lang);
          assert.deepEqual(receipt.input, ['deviceId', deviceId]);
          assert.equal(receipt.http, 200);
          assert.equal(receipt.type, 'application/json');
          assert.equal(receipt.body.code, code);
        }
        const body = receipt?.body ?? { code, msg: 'Controlled reply ' + key };
        const type = receipt?.type ?? 'application/json';
        const data = download ? new Blob([JSON.stringify(body)], { type }) : body;
        f.handlers.set(method + ' ' + path, () => ({
          status: receipt?.http ?? 200, body: data, headers: { 'content-type': type },
        }));

        const run = download
          ? f.s.http.download(path, { deviceId }, filename)
          : createFunctionLogApi(f.s.http).listLog({ deviceId });
        const error: unknown = await run.catch((reason: unknown) => reason);
        assert.ok(error instanceof ApiError);
        const call = f.calls[0]!;
        assert.equal(f.calls.length, 1);
        assert.equal(call.headers.get('language'), lang);
        assert.equal(call.url, path);
        assert.equal(call.method?.toUpperCase(), method);
        if (download) {
          assert.equal(call.responseType, 'blob');
          assert.equal(call.headers.get('Content-Type'), 'application/x-www-form-urlencoded');
          assert.equal(new URLSearchParams(String(call.data)).get('deviceId'), deviceId);
        } else {
          assert.deepEqual(call.params, { deviceId });
        }
        const loading = f.loading();
        console.log('R36-VUE ' + JSON.stringify({
          key, source: receipt ? 'MockMvc' : 'synthetic', line: receipt?.line, path,
          language: call.headers.get('language'), blob: data instanceof Blob,
          code: error.code, kind: error.kind, message: error.message,
          alerts: f.errors, saves: f.saved.length, ...loading,
        }));
        assert.equal(error.code, code);
        assert.equal(error.kind, denied ? 'forbidden' : 'business');
        assert.equal(error.message, denied ? f.s.t('request.forbidden') : body.msg);
        assert.deepEqual(f.errors, [error.message]);
        assert.deepEqual(f.warnings, []);
        assert.deepEqual(f.saved, []);
        const count = Number(download);
        assert.deepEqual(loading, { loadings: count, closes: count });
        if (receipt && !denied) {
          assert.equal(error.message, lang === 'zh-CN' ? '设备 ID 格式无效。' : 'Invalid device ID format.');
          assert.ok(!error.message.includes(deviceId));
        }
      });
    }
  }

  test('R36 服务日志正常列表与文件下载对照 ' + lang, async () => {
    const f = harness({ token: crypto.randomUUID() });
    await f.s.setLanguage(lang);
    const list = { code: 200, rows: [], total: 0 };
    f.handlers.set('GET /iot/log/list', () => ({ body: list }));
    f.handlers.set('POST /iot/log/export', () => ({
      body: new Blob(['controlled'], { type: 'application/vnd.ms-excel' }),
    }));
    const params = { deviceId: '17' };
    assert.deepEqual(await createFunctionLogApi(f.s.http).listLog(params), list);
    await f.s.http.download('/iot/log/export', params, filename);
    assert.deepEqual(f.calls.map(c => c.headers.get('language')), [lang, lang]);
    assert.deepEqual(f.errors, []);
    assert.deepEqual(f.saved, [filename]);
    assert.deepEqual(f.loading(), { loadings: 1, closes: 1 });
  });
}
