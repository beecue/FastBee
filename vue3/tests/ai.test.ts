import assert from 'node:assert/strict';
import { test } from 'node:test';
import { all, click, fixture, reply, route } from './r09-fixture';
import { settle } from './memory-renderer';
import { consume, requestId, sendStream, type Ask } from '../src/core/ai-stream';
import { createDynamicRoutes } from '../src/router/dynamic';
import type { Entry, Model, Provider, Session } from '../src/api/ai';

const threadId=requestId(), messageId='9007199254740993';
const encode = (value:string) => new TextEncoder().encode(value);
function frame(ask:Ask, type:string, fields:Record<string,string>={}) {
  return 'data: '+JSON.stringify({threadId:ask.sessionId??threadId,messageId,runId:ask.requestId,type,...fields})+'\r\n\r\n';
}
function parts(ask:Ask) {
  return [frame(ask,'RUN_STARTED'),frame(ask,'TEXT_MESSAGE_START',{role:'assistant'}),
    frame(ask,'TEXT_MESSAGE_CONTENT',{delta:'每小时'}),frame(ask,'TEXT_MESSAGE_CONTENT',{delta:'120次'}),
    frame(ask,'TEXT_MESSAGE_END'),frame(ask,'RUN_FINISHED')];
}
const sse=(body:BodyInit)=>new Response(body,{headers:{'content-type':'text/event-stream;charset=UTF-8'}});

test('分字节解析中文，严格核对会话、请求和唯一终态',async()=>{
  const ask={requestId:requestId(),message:'它一小时上报几次'}, events=parts(ask);
  const seen:string[]=[];
  const read=(raw:string)=>consume(new ReadableStream({start(c){
    for(const b of encode(raw))c.enqueue(new Uint8Array([b]));
    c.close();
  }}),ask,{start:id=>seen.push(id),delta:text=>seen.push(text)},new AbortController().signal);
  await read(':heartbeat\r\n\r\n'+events.join(''));
  assert.deepEqual(seen,[threadId,'每小时','120次']);
  for(const bad of [events.slice(0,-1).join(''),events.concat(events[5]).join(''),
    events.join('').replaceAll(ask.requestId,requestId()),events.join('').replace('TEXT_MESSAGE_START','TOOL_CALL'),
    events[0]+events[1]+frame(ask,'RUN_ERROR',{message:'stop'}),events[0]+events[1]+events[2].replace(threadId,requestId()),
    events[0]+events[1]+events[2].replace(messageId,'1')])await assert.rejects(read(bad));
});

test('三个组件只在对应权限下生成动态路由，撤权后移除',async()=>{
  const f=fixture(), page={render:()=>null}, names=['chat','chatRecord','modelService'];
  const source=names.map(name=>({path:'/ai/'+name,component:'ai/'+name+'/index'}));
  const routes=createDynamicRoutes(f.router,Object.fromEntries(source.map(n=>[n.component,page])),page,page,page);
  for(const [i,permission] of ['ai:chat:add','ai:chatRecord:list','ai:model:list'].entries()){
    routes.install(source,[],[permission]);
    assert.deepEqual(f.router.getRoutes().filter(r=>r.path.startsWith('/ai/')).map(r=>r.path),[source[i].path]);
    routes.clear();
  }
  assert.equal(routes.install(source,[],[]).entries.length,0);
});

test('发送使用当前登录态和语言，处理 JSON 登录过期与改密，禁止重发',async t=>{
  const f=fixture(['ai:chat:add']), s=f.s, ask={requestId:requestId(),message:'controlled'};
  let invalid=0, change=0, calls=0;
  s.unauthorized=async()=>{invalid++};
  s.passwordRequired=async()=>{change++};
  t.mock.method(globalThis,'fetch',async(url:string,init:RequestInit)=>{
    assert.equal(url,'/prod-api/ai/chat/send/stream');
    const headers=new Headers(init.headers);
    assert.equal(headers.get('authorization'),'Bearer '+s.user.token);
    assert.equal(headers.get('language'),s.preferences.language);
    assert.equal(headers.get('X-Fastbee-AI-Protocol'),'agui-v1');
    assert.deepEqual(JSON.parse(String(init.body)),ask);
    return Response.json(++calls===1?{code:401}:{code:403,needChangePwd:true});
  });
  for(let i=0;i<2;i++)await assert.rejects(sendStream(s,ask,{start(){},delta(){}},new AbortController().signal));
  assert.deepEqual([calls,invalid,change],[2,1,1]);
});

type Chat={draft:string; lines:{content:string;status:string;errorCode?:string}[]; session?:string; send():Promise<void>;
  reset():void; stop():void; open(id:string):Promise<void>; busy:boolean; fault:string};
test('折叠历史栏保留会话、草稿和自定义宽度，窄栏可以直接新建对话',async()=>{
  const f=fixture(['ai:chat:add','ai:chatRecord:list','ai:chatRecord:query']);await route(f);
  f.handlers.set('GET /ai/chatRecord/list',()=>reply({rows:[],total:0}));
  const m=await f.mount('views/ai/chat/index.vue');
  const v=(m.mount() as unknown as {$:{setupState:Chat & {historyWidth:number}}}).$.setupState;
  const sidebar=()=>all(m.container).find(n=>n.type==='aside')!;
  const buttons=()=>all(sidebar().children[0]!).filter(n=>n.type==='button');
  const separator=()=>all(sidebar()).find(n=>n.props.role==='separator');
  try {
    v.historyWidth=336;v.session=threadId;v.draft='还没发送的问题';await settle();
    assert.equal(separator()?.props['aria-valuenow'],336);
    await click(buttons()[2]!);
    assert.equal(buttons().length,2);
    assert.ok(buttons()[0]!.props['aria-label']);
    assert.equal(buttons()[1]!.props['aria-expanded'],false);
    assert.equal(separator(),undefined);
    await click(buttons()[1]!);
    assert.equal(buttons()[2]!.props['aria-expanded'],true);
    assert.equal(separator()?.props['aria-valuenow'],336);
    assert.equal(v.session,threadId);
    assert.equal(v.draft,'还没发送的问题');
    await click(buttons()[2]!);
    await click(buttons()[0]!);
    assert.equal(v.session,undefined);
    assert.equal(v.draft,'');
    assert.equal(buttons()[1]!.props['aria-expanded'],false);
    assert.deepEqual(f.calls.map(call=>call.url),['/ai/chatRecord/list']);
  } finally {m.unmount()}
});

test('只有发送权限也能连续追问，新会话清空历史，先显示首段，停止后忽略迟到事件',async t=>{
  const f=fixture(['ai:chat:add']);await route(f);
  const asks:Ask[]=[], signals:AbortSignal[]=[];
  let controller!:ReadableStreamDefaultController<Uint8Array>;
  t.mock.method(globalThis,'fetch',async(_url:string,init:RequestInit)=>{
    const ask:Ask=JSON.parse(String(init.body));
    asks.push(ask);signals.push(init.signal!);
    if(asks.length!==3)return sse(parts(ask).join(''));
    return sse(new ReadableStream<Uint8Array>({start(c){controller=c;c.enqueue(encode(parts(ask).slice(0,3).join('')));}}));
  });
  const m=await f.mount('views/ai/chat/index.vue'), v=(m.mount() as unknown as { $: {setupState:unknown} }).$.setupState as Chat;
  try {
    v.draft='设备每分钟上报 2 次'; await v.send();
    v.draft='它一小时上报几次'; await v.send();
    assert.equal(asks[0].sessionId,undefined);assert.equal(asks[1].sessionId,threadId);
    assert.notEqual(asks[0].requestId,asks[1].requestId);
    assert.equal(v.lines.at(-1)?.content,'每小时120次');
    assert.equal(v.lines.at(-1)?.status,'SUCCESS');
    v.reset();v.draft='新问题';
    const sending=v.send();await settle();
    assert.equal(v.lines.at(-1)?.content,'每小时');assert.equal(v.busy,true);
    v.draft='并发';await v.send();assert.equal(asks.length,3);
    v.stop();assert.equal(signals[2].aborted,true);
    assert.equal(v.lines.at(-1)?.status,'CANCELLED');
    v.reset();
    // 取消已使旧 reader 失效，即使传输层尝试回填迟到帧也不能覆盖新页面。
    assert.throws(()=>controller.enqueue(encode(parts(asks[2]).slice(3).join(''))), TypeError);
    await sending;assert.equal(v.lines.length,0);assert.equal(v.session,undefined);
    assert.ok(!f.calls.some(x=>x.url?.includes('chatRecord')));
  }finally{m.unmount();}
});

test('历史切换关闭旧流，续聊沿用本人历史 ID，未完成的流不显示成功',async t=>{
  const f=fixture();await route(f);
  const other=requestId();
  f.handlers.set('GET /ai/chatRecord/list',()=>reply({rows:[],total:0}));
  f.handlers.set('GET /ai/chatRecord/'+other,()=>reply([{role:'user',content:'<img src=x>',status:'SUCCESS'}]));
  let c!:ReadableStreamDefaultController<Uint8Array>,signal!:AbortSignal;
  t.mock.method(globalThis,'fetch',async(_url:string,init:RequestInit)=>{
    const ask=JSON.parse(String(init.body)) as Ask;
    if(ask.sessionId) {
      assert.equal(ask.sessionId,other);
      return sse(parts(ask).slice(0,-1).join(''));
    }
    signal=init.signal!;
    return sse(new ReadableStream<Uint8Array>({start(stream){c=stream;stream.enqueue(encode(parts(ask)[0]));}}));
  });
  const m=await f.mount('views/ai/chat/index.vue'), v=(m.mount() as unknown as { $: {setupState:unknown} }).$.setupState as Chat;
  try{
    v.draft='测试'; const first=v.send();await settle();await v.open(other);
    assert.equal(signal.aborted,true);assert.throws(()=>c.close(),TypeError);await first;
    assert.equal(v.session,other);assert.equal(v.lines[0].content,'<img src=x>');
    v.draft='追问';await v.send();assert.equal(v.lines.at(-1)?.status,'UNKNOWN');
    assert.ok(v.fault);
  } finally {m.unmount();}
});

test('记录页仅按权限读取详情和删除，撤权清除旧记录',async()=>{
  const f=fixture(['ai:chatRecord:list','ai:chatRecord:query']);await route(f);
  f.handlers.set('GET /ai/chatRecord/list',()=>reply({rows:[{sessionId:threadId,title:'demo',turnNo:1,status:'SUCCESS'}],total:1}));
  f.handlers.set('GET /ai/chatRecord/'+threadId,()=>reply([{messageId,content:'话题',role:'assistant',status:'SUCCESS'}]));
  const m=await f.mount('views/ai/chatRecord/index.vue'),v=(m.mount() as unknown as { $: {setupState:unknown} }).$.setupState as {
    rows:Session[];messages:Entry[];detail(row:Session):Promise<void>;remove(row:Session):Promise<void>};
  try{
    await settle();assert.equal(v.rows.length,1);await v.detail(v.rows[0]);
    assert.equal(v.messages[0].messageId,messageId);
    await v.remove(v.rows[0]);assert.equal(f.calls.length,2);
    f.s.user.permissions=[];await settle();assert.equal(v.messages.length,0);assert.equal(v.rows.length,0);
  }finally{m.unmount();}
});

test('管理页只读角色不加载厂商，不能触发新增',async()=>{
  const f=fixture(['ai:model:list']);await route(f);
  f.handlers.set('GET /ai/model/list',()=>reply([]));
  const m=await f.mount('views/ai/modelService/index.vue'),v=(m.mount() as unknown as { $: {setupState:unknown} }).$.setupState as {open():Promise<void>;dialog:boolean};
  try{await settle();await v.open();assert.equal(v.dialog,false);assert.deepEqual(f.calls.map(x=>x.url),['/ai/model/list']);}
  finally{m.unmount();}
});

test('管理页编辑厂商不回填密钥，切换页签后抛弃旧详情',async()=>{
  const f=fixture();await route(f);
  const p:Provider={providerId:'2',code:'demo',name:'test',enabled:true,configured:true,endpoint:'https://example.org',adapter:'OPENAI'};
  f.handlers.set('GET /ai/model/list',()=>reply([]));f.handlers.set('GET /ai/provider/list',()=>reply([p]));
  f.handlers.set('GET /ai/provider/2',()=>reply(p));
  const m=await f.mount('views/ai/modelService/index.vue'),v=(m.mount() as unknown as { $: {setupState:unknown} }).$.setupState as {
    tab:string;key:string;dialog:boolean;open(row:Provider|Model):Promise<void>;provider:Provider};
  try{
    await settle();v.tab='provider';await v.open(p);
    assert.ok(v.dialog);assert.equal(v.key,'');assert.equal(v.provider.code,'demo');
    v.key='discard';v.tab='model';assert.equal(v.key,'');assert.equal(v.dialog,false);
    v.tab='provider';const old=v.open(p);v.tab='model';await old;assert.equal(v.dialog,false);
  }finally{m.unmount();}
});

test('两种语言按固定错误码显示当前及历史终态，不信任上游文案',async t=>{
  const f=fixture();await route(f);
  const cases=[
    ['TIMEOUT','TIMEOUT'],['UNKNOWN','UNKNOWN'],['CANCELLED','CANCELLED'],['FAILED','FAILED'],
    ['KEY','FAILED'],['untrusted-value','UNKNOWN'],['SUCCESS','UNKNOWN'],
  ] as const;
  let code:string='', calls=0;
  f.handlers.set('GET /ai/chatRecord/list',()=>reply({rows:[],total:0}));
  f.handlers.set('GET /ai/chatRecord/'+threadId,()=>reply(cases.map(([errorCode,status],i)=>({
    messageId:String(i+1),content:'已有片段',role:'assistant',status,errorCode,
  }))));
  t.mock.method(globalThis,'fetch',async(_url:string,init:RequestInit)=>{
    calls++;
    const ask=JSON.parse(String(init.body)) as Ask;
    return sse(parts(ask).slice(0,3).join('')+frame(ask,'RUN_ERROR',{code,message:'synthetic-private'}));
  });
  const m=await f.mount('views/ai/chat/index.vue');
  const v=(m.mount() as unknown as {$:{setupState:Chat}}).$.setupState;
  try {
    for(const language of ['zh-CN','en-US'] as const){
      f.s.i18n.global.locale.value=language;
      for (const [sent,state] of cases){
        code=sent;
        v.reset();v.draft='测试';await v.send();await settle();
        const expected=sent==='untrusted-value'||sent==='SUCCESS'?'UNKNOWN':sent;
        assert.equal(v.lines.at(-1)?.status,state);
        assert.equal(v.lines.at(-1)?.errorCode,expected);
        assert.equal(v.lines.at(-1)?.content,'每小时');
        assert.equal(v.busy,false);
        assert.equal(v.fault,f.s.t(expected==='UNKNOWN'?'ai.interrupted':'ai.errors.'+expected));
        assert.ok(!v.fault.includes('synthetic-private')&&!v.fault.startsWith('ai.'));
        assert.match(v.fault,language==='zh-CN'?/[一-龥]/:/[a-z]/i);
        assert.ok(m.text().includes(f.s.t('ai.status.'+state)));
      }
      await v.open(threadId);await settle();
      assert.deepEqual(v.lines.map(row=>row.status),cases.map(pair=>pair[1]));
      assert.equal(v.lines.at(-1)?.errorCode,'UNKNOWN');
      assert.ok(m.text().includes(f.s.t('ai.status.TIMEOUT')));
    }
    assert.equal(calls,cases.length*2);
  }finally{m.unmount();}
});

test('运行记录列表及详情仅显示允许的状态和脱敏错误码',async()=>{
  const f=fixture();await route(f);
  const cases=['SUCCESS','TIMEOUT','UNKNOWN','CANCELLED','FAILED','RUNNING','untrusted-value'];
  f.handlers.set('GET /ai/chatRecord/list',()=>reply({
    rows:cases.map((status,i)=>({sessionId:i===0?threadId:requestId(),title:'测试',status})),total:cases.length,
  }));
  f.handlers.set('GET /ai/chatRecord/'+threadId,()=>reply(cases.map((status,i)=>({
    messageId:String(i+1),role:'assistant',status,errorCode:i===0||status==='RUNNING'?null:status,
  }))));
  const m=await f.mount('views/ai/chatRecord/index.vue');
  const v=(m.mount() as unknown as {$:{setupState:{rows:Session[];messages:Entry[];detail(row:Session):Promise<void>}}}).$.setupState;
  try{
    await settle();await v.detail(v.rows[0]);
    const expected=cases.slice(0,-1).concat('UNKNOWN');
    assert.deepEqual(v.rows.map(row=>row.status),expected);
    assert.deepEqual(v.messages.map(row=>row.status),expected);
    assert.deepEqual(v.messages.map(row=>row.errorCode),[undefined,'TIMEOUT','UNKNOWN','CANCELLED','FAILED',undefined,'UNKNOWN']);
  }finally{m.unmount();}
});

test('没有响应头、JSON 拒绝体不完整或生成悬停时有总时限，终态后不等连接永久关闭',async t=>{
  const f=fixture(['ai:chat:add']);await route(f);
  const m=await f.mount('views/ai/chat/index.vue');
  const v=(m.mount() as unknown as {$:{setupState:Chat}}).$.setupState;
  const signals:AbortSignal[]=[];
  let mode='', cancelled=0;
  t.mock.method(globalThis,'fetch',async(_url:string,init:RequestInit)=>{
    signals.push(init.signal!);
    if(mode==='headers')return new Promise<Response>(()=>{});
    const ask=JSON.parse(String(init.body)) as Ask;
    const stream=new ReadableStream<Uint8Array>({
      start(c){
        if(mode==='json')c.enqueue(encode('{'));
        if(mode==='partial')c.enqueue(encode(parts(ask).slice(0,3).join('')));
        if(mode==='complete')c.enqueue(encode(parts(ask).join('')));
      },
      cancel(){cancelled++;return new Promise<void>(()=>{});},
    });
    return mode==='json'?new Response(stream,{headers:{'content-type':'application/json'}}):sse(stream);
  });
  try{
    t.mock.timers.enable({apis:['setTimeout']});
    for(const scenario of ['headers','json','silent','partial','complete']){
      mode=scenario;
      v.reset();v.draft='测试';const sending=v.send();
      // 刚好在截止前收到成功帧，检查尾部重复帧期间也不得被原定时器降为超时。
      if(scenario==='complete')t.mock.timers.tick(134999);
      for(let i=0;i<20;i++)await Promise.resolve();
      assert.equal(v.busy,true);
      const completed=scenario==='complete';
      t.mock.timers.tick(completed?250:135000);
      await sending;
      assert.equal(v.busy,false);
      assert.equal(signals.at(-1)?.aborted,true);
      assert.equal(v.lines.at(-1)?.status,completed?'SUCCESS':'TIMEOUT',scenario);
      if(completed)assert.equal(v.lines.at(-1)?.content,'每小时120次');
    }
    assert.equal(cancelled,3);
    assert.equal(signals.length,5);
  }finally{t.mock.timers.reset();m.unmount();}
});

test('建流前业务拒绝使用本地化文案，不泄露原始错误或生成第二次请求',async t=>{
  const f=fixture(['ai:chat:add']);await route(f);
  const m=await f.mount('views/ai/chat/index.vue');
  const v=(m.mount() as unknown as {$:{setupState:Chat}}).$.setupState;
  let calls=0;
  t.mock.method(globalThis,'fetch',async()=>{
    calls++;
    return Response.json({code:500,errorCode:'REPLAY',msg:'synthetic-private'});
  });
  try{
    v.draft='测试';await v.send();
    assert.equal(v.lines.at(-1)?.status,'FAILED');
    assert.equal(v.lines.at(-1)?.errorCode,'REPLAY');
    assert.equal(v.fault,f.s.t('ai.errors.REPLAY'));
    assert.equal(calls,1);
  }finally{m.unmount();}
});

test('侧栏有权恢复最近会话，追问沿用 ID，整页草稿和侧栏草稿独立，撤权后全部清空', async t => {
  const f = fixture();
  await route(f);
  f.handlers.set('GET /ai/chatRecord/list', () => reply({
    rows: [{ sessionId: threadId, title: '网关排查', lastMessageAt: new Date().toISOString(), status: 'SUCCESS' }], total: 1,
  }));
  f.handlers.set('GET /ai/chatRecord/' + threadId, () => reply([
    { role: 'user', content: '设备离线', status: 'SUCCESS' },
    { role: 'assistant', content: '检查网络。', status: 'SUCCESS' },
  ]));
  const asks: Ask[] = [];
  t.mock.method(globalThis, 'fetch', async (_url: string, init: RequestInit) => {
    const ask = JSON.parse(String(init.body)) as Ask;
    asks.push(ask);
    return sse(parts(ask).join(''));
  });
  const full = await f.mount('views/ai/chat/index.vue');
  const panel = await f.mount('views/ai/chat/index.vue', { panel: true });
  const page = (full.mount() as unknown as { $: { setupState: Chat } }).$.setupState;
  const view = (panel.mount() as unknown as { $: { setupState: Chat } }).$.setupState;
  try {
    page.draft = '独立草稿';
    await settle();
    assert.equal(view.session, threadId);
    assert.equal(view.lines.length, 2);
    assert.equal(page.session, undefined);
    view.draft = '继续排查';
    await view.send();
    assert.equal(asks[0]?.sessionId, threadId);
    assert.equal(view.lines.at(-1)?.status, 'SUCCESS');
    assert.equal(page.draft, '独立草稿');
    assert.equal(page.lines.length, 0);
    f.s.user.permissions = [];
    await settle();
    assert.equal(view.lines.length, 0);
    assert.equal(view.session, undefined);
    assert.equal(page.draft, '');
    view.draft = '已撤权';
    await view.send();
    assert.equal(asks.length, 1);
  } finally { panel.unmount(); full.unmount(); }
});

test('首次打开助手时，迟到的历史不能覆盖已输入的问题或主动新建的空会话', async () => {
  for (const mode of ['typed', 'new']) {
    const f = fixture(['ai:chat:add', 'ai:chatRecord:list', 'ai:chatRecord:query']);
    await route(f);
    let release!: () => void;
    const delayed = new Promise<void>(resolve => { release = resolve; });
    f.handlers.set('GET /ai/chatRecord/list', async () => {
      await delayed;
      return reply({ rows: [{ sessionId: threadId, title: '之前的问题', status: 'SUCCESS' }], total: 1 });
    });
    const panel = await f.mount('views/ai/chat/index.vue', { panel: true });
    const view = (panel.mount() as unknown as { $: { setupState: Chat } }).$.setupState;
    try {
      await settle();
      if (mode === 'typed') view.draft = '保留草稿';
      else view.reset();
      release();
      await settle();
      assert.equal(view.session, undefined);
      assert.equal(view.draft, mode === 'typed' ? '保留草稿' : '');
      assert.deepEqual(f.calls.map(call => call.url), ['/ai/chatRecord/list']);
    } finally { panel.unmount(); }
  }
});

test('默认请求省略模型，显式选模传递字符串主键且撤权后不发请求', async t => {
  const f = fixture(['ai:chat:add', 'ai:model:list']);
  const asks: Ask[] = [];
  t.mock.method(globalThis, 'fetch', async (_url: string, init: RequestInit) => {
    const ask = JSON.parse(String(init.body)) as Ask;
    asks.push(ask);
    return sse(parts(ask).join(''));
  });
  const submit = (modelId?: string) => sendStream(f.s, { message: '测试', requestId: requestId(), modelId },
    { start() {}, delta() {} }, new AbortController().signal);
  await submit('9007199254740993');
  assert.equal(asks[0]?.modelId, '9007199254740993');
  f.s.user.permissions = ['ai:chat:add'];
  await assert.rejects(submit('9007199254740993'));
  await submit();
  assert.equal(asks.length, 2);
  assert.ok(!Object.hasOwn(asks[1]!, 'modelId'));
});

test('附件只在本机按 UTF-8 读取，发送内容保留文件名和原文，拒绝二进制、损坏和超长文本', async () => {
  const { composeMessage, readAttachment, messageLimit } = await import('../src/views/ai/chat/attachment');
  const sample = await readAttachment(new File(['温度,湿度\n30,67'], '设备.CSV'));
  assert.equal(composeMessage('请分析', [sample]), '请分析\n\n--- 设备.CSV ---\n温度,湿度\n30,67');
  assert.equal(composeMessage('普通问题', []), '普通问题');
  await assert.rejects(readAttachment(new File(['x'], 'data.bin')), /fileType/);
  await assert.rejects(readAttachment(new File([new Uint8Array([0xff])], 'data.log')), /fileEncoding/);
  await assert.rejects(readAttachment(new File(['text\0'], 'data.txt')), /fileEncoding/);
  await assert.rejects(readAttachment(new File(['a'.repeat(messageLimit + 1)], 'data.md')), /tooLong/);
});
