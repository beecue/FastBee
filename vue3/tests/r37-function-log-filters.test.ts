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

// 联合复核加载本轮 MockMvc 原响应。单独执行只检查合成消息经请求层透传。
const source = process.env.R37_RECEIPTS;
const report: { cases: Record<string, Receipt> } | undefined = source
  ? JSON.parse(readFileSync(source, 'utf8')) : undefined;
const messages = {
  funType: ['日志类型格式无效。', 'Invalid log type format.'],
  mode: ['模式格式无效。', 'Invalid mode format.'],
  userId: ['用户 ID 格式无效。', 'Invalid user ID format.'],
  resultCode: ['结果码格式无效。', 'Invalid result code format.'],
};

for (const [field, labels] of Object.entries(messages)) {
  const inputs = {
    invalid: 'wrong-kind',
    high: field === 'userId' ? '9223372036854775808' : '2147483648',
    low: field === 'userId' ? '-9223372036854775809' : '-2147483649',
    denied: 'wrong-kind',
  };
  for (const lang of ['zh-CN', 'en-US'] as const) {
    for (const method of ['GET', 'POST'] as const) {
      const download = method === 'POST';
      const path = download ? '/iot/log/export' : '/iot/log/list';
      for (const [kind, value] of Object.entries(inputs)) {
        const key = [method, lang, field, kind].join('/');
        test('R37 服务日志数值条件 ' + key, async () => {
          const f = harness({ token: crypto.randomUUID() });
          await f.s.setLanguage(lang);
          const denied = kind === 'denied';
          const code = denied ? 403 : 500;
          const receipt = report?.cases[key];
          if (report) {
            assert.ok(receipt && receipt.line > 0);
            assert.deepEqual([receipt.method, receipt.path, receipt.lang], [method, path, lang]);
            assert.deepEqual(receipt.input, [field, value]);
            assert.deepEqual([receipt.http, receipt.type, receipt.body.code], [200, 'application/json', code]);
          }
          const params = { [field]: value };
          const body = receipt?.body ?? { code, msg: 'Controlled reply ' + key };
          const type = receipt?.type ?? 'application/json';
          const data = download ? new Blob([JSON.stringify(body)], { type }) : body;
          f.handlers.set(method + ' ' + path, () => ({
            status: receipt?.http ?? 200, body: data, headers: { 'content-type': type },
          }));
          const run = download
            ? f.s.http.download(path, params, 'logs.xlsx')
            : createFunctionLogApi(f.s.http).listLog(params);
          const error: unknown = await run.catch((reason: unknown) => reason);
          assert.ok(error instanceof ApiError);
          assert.equal(f.calls.length, 1);
          const call = f.calls[0]!;
          assert.equal(call.headers.get('language'), lang);
          assert.equal(call.method?.toUpperCase(), method);
          assert.equal(call.url, path);
          if (download) {
            assert.equal(call.responseType, 'blob');
            assert.equal(call.headers.get('Content-Type'), 'application/x-www-form-urlencoded');
            assert.equal(call.data, new URLSearchParams(params).toString());
          } else {
            assert.deepEqual(call.params, params);
          }
          assert.equal(error.code, code);
          assert.equal(error.kind, denied ? 'forbidden' : 'business');
          assert.equal(error.message, denied ? f.s.t('request.forbidden') : body.msg);
          assert.deepEqual(f.errors, [error.message]);
          assert.deepEqual(f.warnings, []);
          assert.deepEqual(f.saved, []);
          assert.deepEqual(f.loading(), { loadings: Number(download), closes: Number(download) });
          console.log('R37-VUE ' + JSON.stringify({
            key, source: receipt ? 'MockMvc' : 'synthetic', line: receipt?.line, path,
            language: call.headers.get('language'), blob: data instanceof Blob,
            code: error.code, kind: error.kind, message: error.message,
            alerts: f.errors, saves: f.saved.length, ...f.loading(),
          }));
          if (receipt && !denied) {
            assert.equal(error.message, labels[lang === 'zh-CN' ? 0 : 1]);
            assert.ok(!error.message.includes(value));
          }
        });
      }
    }
  }
}

// 零值是有效条件。大整数按调用方的字符串原样传递，避免先转为 JS 数值。
for (const lang of ['zh-CN', 'en-US'] as const) {
  test('R37 正常列表与下载保留零值和长用户 ID ' + lang, async () => {
    const f = harness({ token: crypto.randomUUID() });
    await f.s.setLanguage(lang);
    const params = { funType: 1, mode: 0, userId: '9223372036854775807', resultCode: 0 };
    const list = { code: 200, rows: [{ id: 2 }], total: 3 };
    f.handlers.set('GET /iot/log/list', () => ({ body: list }));
    f.handlers.set('POST /iot/log/export', () => ({
      body: new Blob(['controlled'], { type: 'application/vnd.ms-excel' }),
    }));
    assert.deepEqual(await createFunctionLogApi(f.s.http).listLog(params), list);
    await f.s.http.download('/iot/log/export', params, 'logs.xlsx');
    assert.deepEqual(f.calls.map(c => c.headers.get('language')), [lang, lang]);
    assert.deepEqual(f.calls[0]!.params, params);
    assert.deepEqual(Object.fromEntries(new URLSearchParams(String(f.calls[1]!.data))), {
      funType: '1', mode: '0', userId: '9223372036854775807', resultCode: '0',
    });
    assert.deepEqual(f.errors, []);
    assert.deepEqual(f.saved, ['logs.xlsx']);
    assert.deepEqual(f.loading(), { loadings: 1, closes: 1 });
  });
}
