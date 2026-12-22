import assert from 'node:assert/strict';
import { test } from 'node:test';
import { defineComponent, h } from 'vue';
import { RouterView } from 'vue-router';
import { MemoryStorage, PASSWORD_FLAG, TOKEN_KEY } from '../src/utils/storage';
import { harness, info, type Reply } from './harness';
import { mountMemory, textOf } from './memory-renderer';
import { all, click, component, deferred, settle, update } from './r13-fixture';

const read = 'GET /getInfo', menu = 'GET /getRouters', logout = 'POST /logout';
const login = 'POST /login', bind = 'POST /auth/bind/login', password = 'PUT /system/user/profile/updatePwd';
const keys = [TOKEN_KEY, PASSWORD_FLAG, 'fastbee.rememberedLogin', 'fastbee.rememberedLoginKey'];
const account = () => ({ username: crypto.randomUUID().slice(0, 8), password: crypto.randomUUID().slice(0, 14) });
type Account = ReturnType<typeof account>;

// 下标依次对应共享会话、改密标记、记住记录及其密钥。只累计操作次数。
class SharedStorage extends MemoryStorage {
  writes = keys.map(() => 0);
  removals = keys.map(() => 0);
  override setItem(key: string, value: string) {
    if (keys.includes(key)) this.writes[keys.indexOf(key)]++;
    super.setItem(key, value);
  }
  override removeItem(key: string) {
    if (keys.includes(key)) this.removals[keys.indexOf(key)]++;
    super.removeItem(key);
  }
  snapshot() {
    return { writes: [...this.writes], removals: [...this.removals], present: keys.map(key => this.getItem(key) !== null) };
  }
}

function identity(id: number, locked: boolean) {
  return { ...info(locked), user: { userId: id, userName: 'operator' + id } };
}

async function page(storage: SharedStorage, path: string, id: number, locked: boolean) {
  const f = harness({ storage, components: {
    login: await component('views/login.vue'), password: await component('views/change-password.vue'),
    error: await component('views/error.vue'), register: await component('views/register.vue'),
  } });
  const { s, router, handlers } = f;
  // 新实例不注入令牌。保留守卫执行和服务端返回之前的初值。
  const initial = { token: s.user.token, locked: s.user.needChangePwd, ready: s.user.ready, calls: f.calls.length };
  const issued = crypto.randomUUID();
  for (const action of [login, bind]) handlers.set(action, () => ({ body: { code: 200, token: issued } }));
  handlers.set(read, () => ({ body: identity(id, locked) }));
  handlers.set('GET /captchaImage', () => ({ body: { code: 200, captchaEnabled: false } }));
  handlers.set('GET /auth/checkBindId/sample', () => ({ body: { code: 200, msg: 'sample' } }));
  const m = mountMemory(defineComponent({ setup: () => () => h(RouterView) }), s);
  const route = () => router.currentRoute.value.path;
  const names = () => f.calls.map(c => c.method!.toUpperCase() + ' ' + c.url);
  const count = (key: string) => names().filter(name => name === key).length;
  const owned = (token: string) => f.calls.every(c => {
    const anonymous = ['/captchaImage', '/login', '/auth/bind/login', '/auth/checkBindId/sample'].includes(c.url!);
    return anonymous ? !c.headers.has('Authorization') : !!token && c.headers.get('Authorization') === 'Bearer ' + token;
  });
  const nodes = () => all(m.container);
  const fields = () => nodes().filter(n => typeof n.props['onUpdate:modelValue'] === 'function' && n.props.class !== 'language-select');
  const press = async (key: string) => {
    const button = nodes().find(n => n.type === 'button' && textOf(n).trim() === s.t(key));
    assert.ok(button, '未找到按钮 ' + key);
    await click(button);
  };
  const submit = async (...values: Array<string | boolean>) => {
    const controls = fields(); assert.equal(controls.length, values.length);
    values.forEach((value, i) => update(controls[i], value));
    const send = nodes().find(n => typeof n.props.onSubmit === 'function')?.props.onSubmit;
    assert.ok(typeof send === 'function');
    await send({ preventDefault() {} }); await settle();
  };
  const signIn = (data: Account, keep: boolean) => submit(data.username, data.password, keep);
  const fill = async (expected?: Account) => {
    const matches = () => {
      const inputs = fields();
      return inputs.length === 3 && inputs[0].props.modelValue === (expected?.username ?? '') &&
        inputs[1].props.modelValue === (expected?.password ?? '') && inputs[2].props.modelValue === !!expected;
    };
    const saved = await s.remembered.load(); await settle();
    for (let i = 0; saved && !matches() && i < 30; i++) await new Promise(resolve => setTimeout(resolve, 5));
    return { stored: !!saved, matched: expected ? saved?.username === expected.username && saved.password === expected.password : !saved,
      filled: matches(), page: route() === '/login' && m.text().includes(s.t('auth.login')) };
  };
  await router.push(path);
  m.mount(); await settle();
  return { ...f, ...m, issued, initial, route, names, count, owned, press, signIn, submit, fill };
}
type Page = Awaited<ReturnType<typeof page>>;

type Event = '需改密' | '正常' | 'HTTP403改密' | '业务403改密' | 'HTTP403拒绝' | '业务403拒绝' |
  'HTTP401' | '业务401' | '离页取消' | '退出' | '改密成功' | '改密后退出';
const reads: Event[] = ['需改密', '正常', 'HTTP403改密', '业务403改密', 'HTTP403拒绝', '业务403拒绝', 'HTTP401', '业务401'];
const cleanup: Event[] = ['离页取消', '退出', '改密成功', '改密后退出'];

function answer(event: Event): Reply {
  if (event.includes('403')) return { status: event.startsWith('HTTP') ? 403 : 200,
    body: { code: 403, needChangePwd: event.endsWith('改密') } };
  if (event.includes('401')) return { status: event.startsWith('HTTP') ? 401 : 200, body: { code: 401 } };
  return { body: event === '需改密' || event === '正常' ? identity(1, event === '需改密') : { code: 200 } };
}

async function pauseFirst(a: Page, event: Event, retry: boolean) {
  const active = ['退出', '改密成功', '改密后退出'].includes(event);
  const action = event === '改密成功' ? password : active ? logout : read;
  const entered = deferred<void>(), late = deferred<Reply>(), data = account();
  if (retry || active) {
    if (retry) a.handlers.set(read, () => { throw Error('offline'); });
    await a.signIn(data, true);
    assert.equal(a.route(), retry ? '/session-error' : '/change-password');
    assert.ok(a.text().includes(a.s.t(retry ? 'error.session' : 'auth.changeRequired')));
  }
  a.handlers.set(action, () => { entered.resolve(); return late.promise; });
  const next = 'A9' + crypto.randomUUID().slice(0, 12);
  const waiting = retry ? a.press('app.retry') : event === '退出' ? a.press('app.logout') :
    active ? a.submit(data.password, next, next) : a.signIn(data, true);
  await entered.promise;
  assert.ok(a.s.user.token === a.issued && a.storage.getItem(TOKEN_KEY) === a.issued);
  return async () => {
    if (event === '离页取消') {
      // 导航到恢复页，卸载登录组件并取消其尚未结束的首读。
      await a.router.replace('/session-error'); await settle();
      assert.ok(a.calls.find(c => c.url === '/getInfo')?.signal?.aborted);
    }
    late.resolve(answer(event)); await waiting; await settle();
    if (event === '离页取消') { await a.router.push('/index'); await settle(); }
  };
}

async function verifyFirst(a: Page, event: Event, retry: boolean) {
  const locked = event.endsWith('改密'), rejected = event.endsWith('拒绝');
  const ended = cleanup.includes(event) || event.includes('401');
  assert.equal(a.route(), ended ? '/login' : locked ? '/change-password' : rejected ? '/session-error' : '/index');
  assert.equal(a.s.user.needChangePwd, locked);
  assert.ok(ended ? !a.s.user.token && !a.s.user.ready : a.s.user.token === a.issued);
  assert.equal(a.count(read), retry ? 2 : 1); assert.equal(a.count(menu), event === '正常' ? 1 : 0);
  assert.equal(a.count(login) + a.count(bind), 1); assert.equal(a.warnings.length, event.includes('401') ? 1 : 0);
  assert.equal(a.count(password), event.startsWith('改密') ? 1 : 0);
  assert.equal(a.count(logout), event.includes('退出') || event === '改密成功' ? 1 : 0);
  if (locked) {
    assert.ok(a.text().includes(a.s.t('auth.changeRequired')));
    await assert.rejects(a.s.http.request({ url: '/controlled' }));
    assert.equal(a.count('GET /controlled'), 0); assert.equal(a.route(), '/change-password');
  }
  if (rejected) assert.ok(a.text().includes(a.s.t('error.session')) && !a.s.user.passwordRequiredByServer);
  if (ended) assert.ok(a.text().includes(a.s.t('auth.login')));
  assert.ok(a.owned(a.issued));
}

function verifyAccount(p: Page, owner: string, locked: boolean) {
  assert.ok(p.s.user.token === owner && p.s.user.ready && p.s.user.user?.userId === 2);
  assert.equal(p.route(), locked ? '/change-password' : '/index');
  assert.equal(p.s.user.needChangePwd, locked); assert.equal(p.s.user.menusReady, !locked);
  assert.equal(p.count(read), 1); assert.equal(p.count(menu), locked ? 0 : 1);
  assert.equal(p.count('GET /app/language/list'), locked ? 0 : 1);
  if (locked) assert.ok(p.text().includes(p.s.t('auth.changeRequired')));
  assert.ok(p.owned(owner));
}

function trace(p: Page, owner: string) {
  return { route: p.route(), calls: p.names(), requestsMatched: p.owned(owner), ready: p.s.user.ready,
    present: !!p.s.user.token, locked: p.s.user.needChangePwd, warnings: p.warnings.length, errors: p.errors.length };
}

for (const retry of [false, true]) {
  for (const event of retry ? reads : [...reads, ...cleanup]) {
    const phase = retry ? '恢复' : cleanup.includes(event) ? '清理' : '首读';
    const reg = cleanup.includes(event) || event.includes('401') ? 'REG-17' : 'REG-16';
    const label = 'R33 ' + reg + ' ' + phase + ' ' + event;

    for (const keep of [true, false]) {
      const language = keep ? 'zh-CN' : 'en-US';
      const name = label + ' ' + language + (keep ? ' 乙勾选' : ' 乙取消');
      test(name, async () => {
        const storage = new SharedStorage(), data = account();
        storage.setItem('language', language);
        // 两个已打开的页面分别登录。成功首读和恢复时，乙的改密结论与甲相反。
        const locked = event === '正常' || (!event.endsWith('改密') && !keep);
        const a = await page(storage, retry ? '/login?bindId=sample' : '/login', 1, true);
        const b = await page(storage, retry ? '/login' : '/login?bindId=sample', 2, locked);
        let fresh: Page | undefined;
        try {
          assert.ok(a.pinia !== b.pinia && a.s !== b.s && a.router !== b.router);
          const finish = await pauseFirst(a, event, retry);
          await b.signIn(data, keep);
          verifyAccount(b, b.issued, locked);
          assert.ok(a.issued !== b.issued && a.s.user.token === a.issued);
          const snapshot = () => ({ ...storage.snapshot(), sessionMatches: storage.getItem(TOKEN_KEY) === b.issued,
            flagMatches: storage.getItem(PASSWORD_FLAG) === String(locked) });
          const before = snapshot();
          assert.ok(before.sessionMatches && before.flagMatches);
          assert.deepEqual(before.present, [true, true, keep, keep]);

          await finish();
          await verifyFirst(a, event, retry);
          const after = snapshot();
          verifyAccount(b, b.issued, locked);
          // 对照完整顺序。即使原件提前清了共享键，也要保留新页和实际回填结果。
          fresh = await page(storage, '/index', 2, locked);
          const initial = fresh.initial;
          const firstLoad = { matched: initial.token === b.issued, present: !!initial.token, locked: initial.locked,
            ready: initial.ready, calls: initial.calls };
          const reopened = trace(fresh, b.issued);
          const beforeExit = storage.snapshot(), activeSecond = trace(b, b.issued);
          if (locked) await b.press('app.logout');
          else { await b.s.logout(); await settle(); }
          const fill = await b.fill(keep ? data : undefined);
          const exit = storage.snapshot();
          console.log('R33-PAGE', JSON.stringify({ name, before, after, first: trace(a, a.issued), activeSecond, second: trace(b, b.issued),
            firstLoad, reopened, beforeExit, exit, fill }));
          assert.deepEqual(after, before);
          assert.equal(b.count(login) + b.count(bind), 1);
          assert.equal(b.count(read), 1);
          assert.equal(b.warnings.length + b.errors.length, 0);
          assert.deepEqual(firstLoad, { matched: true, present: true, locked, ready: false, calls: 0 });
          verifyAccount(fresh, b.issued, locked);
          assert.equal(fresh.count(login) + fresh.count(bind), 0);
          assert.ok(b.owned(b.issued)); assert.equal(b.count(logout), 1);
          assert.deepEqual(exit.removals, beforeExit.removals.map((v, i) => v + Number(i < 2)));
          assert.deepEqual(exit.present, [false, false, keep, keep]);
          assert.ok(fill.page && fill.matched && fill.filled && fill.stored === keep);
        } finally { fresh?.unmount(); a.unmount(); b.unmount(); }
      });
    }

    test(label + ' 当前页持有共享令牌', async () => {
      const storage = new SharedStorage();
      const a = await page(storage, retry ? '/login?bindId=sample' : '/login', 1, true);
      try {
        const finish = await pauseFirst(a, event, retry);
        const before = storage.snapshot();
        await finish();
        await verifyFirst(a, event, retry);
        const after = storage.snapshot();
        const cleared = cleanup.includes(event) || event.includes('401');
        const flagMatches = storage.getItem(PASSWORD_FLAG) === (event.endsWith('改密') ? 'true' : event === '正常' ? 'false' : null);
        const sessionMatches = storage.getItem(TOKEN_KEY) === (cleared ? null : a.issued);
        console.log('R33-CONTROL', JSON.stringify({ name: label, before, after, flagMatches, sessionMatches, first: trace(a, a.issued) }));
        assert.ok(flagMatches && sessionMatches);
        const changes = event === '改密成功' ? 1 : 0;
        assert.deepEqual(after.removals.map((v, i) => v - before.removals[i]),
          [Number(cleared), Number(cleared), changes, changes]);
        if (event.endsWith('改密') || event === '正常') assert.ok(after.writes[1] > before.writes[1]);
        assert.equal(after.present[2], ['退出', '正常', '需改密'].includes(event));
        assert.equal(after.present[3], after.present[2]);
      } finally { a.unmount(); }
    });
  }
}

for (const keep of [true, false]) {
  test('R33 REG-17 显式换号接管共享登录 ' + (keep ? '勾选' : '取消'), async () => {
    const storage = new SharedStorage(), data = account();
    const a = await page(storage, '/login', 1, true), b = await page(storage, '/login', 2, false);
    const entered = deferred<void>(), late = deferred<Reply>();
    try {
      await a.signIn(account(), true);
      assert.ok(storage.getItem(TOKEN_KEY) === a.issued && storage.getItem(PASSWORD_FLAG) === 'true');
      const before = storage.snapshot();
      b.handlers.set(read, () => { entered.resolve(); return late.promise; });
      const pending = b.signIn(data, keep); await entered.promise;
      const claimed = storage.getItem(TOKEN_KEY) === b.issued && storage.getItem(PASSWORD_FLAG) === null;
      late.resolve({ body: identity(2, false) }); await pending;
      verifyAccount(b, b.issued, false);
      const after = storage.snapshot();
      await b.s.logout(); await settle();
      const fill = await b.fill(keep ? data : undefined);
      console.log('R33-CONTROL', JSON.stringify({ name: '显式换号', keep, claimed, before, after, fill, second: trace(b, b.issued) }));
      assert.ok(claimed && fill.filled && fill.matched && fill.page);
      assert.equal(after.writes[0] - before.writes[0], 1);
      assert.equal(after.writes[2] - before.writes[2], Number(keep));
      assert.equal(after.removals[2] - before.removals[2], Number(!keep));
      assert.ok(b.owned(b.issued));
    } finally { late.resolve({ body: identity(2, false) }); a.unmount(); b.unmount(); }
  });
}
