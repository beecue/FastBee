import assert from 'node:assert/strict';
import {test} from 'node:test';
import {body, buttons, controlledDevice, fixture, reply, route} from './r09-fixture';
import {deferred, settle} from './r13-fixture';
import type {Entity} from '../src/types/admin';

type Editor = {form: Entity; save(): Promise<void>; load(): Promise<void>; publish?(status: number): Promise<void>};
const product = {productId:9,productName:'P9',categoryId:3,deviceType:1,isAuthorize:0,status:1};
const device = {...controlledDevice,status:1};
const types = ['product','device'] as const;
type Kind = typeof types[number];

async function editor(kind:Kind, query?:string) {
  const f=fixture(), api='/iot/'+kind, key=kind+'Id', source:Entity={...(kind==='product'?product:device)};
  const id=Number(source[key]), detail='GET '+api+'/'+id;
  await route(f,'/fixture?'+(query??key+'='+id));
  const m=await f.mount('views/iot/'+kind+'/'+kind+'-edit.vue');
  const start=async()=>{const v=m.mount() as unknown as Editor;await settle();return v;};
  f.handlers.set(detail,()=>reply({...source}));
  f.handlers.set('POST '+api,()=>reply({...source,[key]:12}));
  f.handlers.set('PUT '+api,()=>reply(1));
  const writes=()=>f.calls.filter(c=>c.url===api&&(c.method==='post'||c.method==='put'));
  const hasSave=()=>buttons(m.container,f.s.t('app.save')).some(b=>!b.props.disabled);
  return {...f,m,start,key,source,detail,api,id,writes,hasSave};
}

const failed=()=>({body:{code:500,msg:'synthetic failure'}});
for(const kind of types){
  for(const issue of ['slow','fail','denied','empty','wrong','noquery'] as const){
    test('R50 '+kind+' 未就绪时拒绝保存和串写 '+issue,async()=>{
      const f=await editor(kind),gate=deferred<void>();
      try{
        if(issue==='noquery')f.s.user.permissions=['iot:device:add','iot:'+kind+':add','iot:'+kind+':edit'];
        f.handlers.set(f.detail,async()=>{
          if(issue==='slow'){await gate.promise;return reply({...f.source});}
          if(issue==='empty')return reply(null);
          if(issue==='wrong')return reply({...f.source,[f.key]:f.id+1});
          return issue==='denied'?{body:{code:403,msg:'denied'}}:failed();
        });
        const v=await f.start();
        const visible=f.hasSave();
        Object.assign(v.form,{...f.source,[f.key]:0});
        await v.save();
        Object.assign(v.form,{[f.key]:f.id+1,isAuthorize:1});
        await settle();await v.save();await v.publish?.(2);
        assert.deepEqual(f.writes().map(c=>c.method),[]);
        assert.equal(visible,false);
        assert.equal(f.calls.some(c=>c.url==='/iot/product/status'),false);
        if(issue==='noquery'){assert.equal(f.calls.some(c=>c.url===f.api+'/'+f.id),false);return;}
        f.handlers.set(f.detail,()=>reply({...f.source}));
        await v.load();gate.resolve();await settle();
        assert.equal(v.form[f.key],f.id);
        await v.save();
        assert.deepEqual(f.writes().map(c=>[c.method,body(c)[f.key]]),[['put',f.id]]);
      }finally{gate.resolve();f.m.unmount();}
    });
  }
  for(const issue of ['tamper','route','session','revoke','leave'] as const){
    test('R50 '+kind+' 绑定当前对象并拒绝迟到结果 '+issue,async()=>{
      const f=await editor(kind),gate=deferred<void>();
      let unmounted=false;
      try{
        if(issue!=='tamper')f.handlers.set(f.detail,async()=>{await gate.promise;return reply({...f.source,[kind+'Name']:'late'});});
        const v=await f.start();
        if(issue==='tamper'){
          for(const value of [0,f.id+1]){
            v.form[f.key]=value;
            await v.save();await v.publish?.(2);
          }
          assert.equal(f.writes().length,0);
          assert.equal(f.calls.some(c=>c.url==='/iot/product/status'),false);
          return;
        }
        f.handlers.set(f.detail,()=>reply({...f.source}));
        if(issue==='route'){
          f.handlers.set('GET '+f.api+'/'+(f.id+1),()=>reply({...f.source,[f.key]:f.id+1}));
          await f.router.push('/fixture?'+f.key+'='+(f.id+1));
        }
        if(issue==='session')f.s.user.epoch++;
        if(issue==='revoke')f.s.user.permissions=['iot:device:add','iot:product:add'];
        if(issue==='leave'){f.m.unmount();unmounted=true;}
        await settle();gate.resolve();await settle();
        assert.notEqual(v.form[kind+'Name'],'late');
        await v.save();
        const expected=issue==='route'||issue==='session'?[['put',issue==='route'?f.id+1:f.id]]:[];
        assert.deepEqual(f.writes().map(c=>[c.method,body(c)[f.key]]),expected);
      }finally{gate.resolve();if(!unmounted)f.m.unmount();}
    });
  }
  for(const issue of ['returned','noid','busy'] as const){
    test('R50 '+kind+' 新增成功后禁止第二次新增 '+issue,async()=>{
      const f=await editor(kind,kind+'Id=0'),gate=deferred<void>();
      try{
        f.handlers.set('POST '+f.api,async()=>{
          if(issue==='busy')await gate.promise;
          return reply(issue==='noid'?{}:{...f.source,[f.key]:12});
        });
        f.handlers.set('GET '+f.api+'/12',()=>reply({...f.source,[f.key]:12}));
        const v=await f.start();Object.assign(v.form,{...f.source,[f.key]:0});
        const writing=v.save();await settle();
        if(issue==='busy')await v.save();
        gate.resolve();await writing;await settle();
        assert.equal(f.writes().length,1);
        assert.equal(f.writes()[0]?.method,'post');
        await v.load();await settle();
        Object.assign(v.form,{...f.source,[f.key]:issue==='noid'?0:12});
        await v.save();
        assert.deepEqual(f.writes().map(c=>[c.method,body(c)[f.key]]),issue==='noid'?[['post',0]]:[['post',0],['put',12]]);
      }finally{gate.resolve();f.m.unmount();}
    });
  }
  test('R50 '+kind+' 拒绝重复路由标识',async()=>{
    const f=await editor(kind,kind+'Id=7&'+kind+'Id=8');
    try{const v=await f.start();Object.assign(v.form,{...f.source,[f.key]:0});await v.save();
      assert.equal(f.writes().length,0);assert.equal(f.hasSave(),false);
    }finally{f.m.unmount();}
  });
}

for(const phase of ['rights','cache','runtime'] as const){
  for(const outcome of ['hold','error','empty','malformed'] as const){
    test('R50 设备准备未完成禁止写入 '+phase+' '+outcome,async()=>{
      const f=await editor('device'),gate=deferred<void>();
      const path={rights:'GET /iot/deviceUser/7/1',cache:'GET /iot/model/cache/9',runtime:'GET /iot/device/runningStatus'}[phase];
      const data={rights:{perms:'log'},cache:'{}',runtime:{thingsModels:[]}}[phase];
      try{
        f.handlers.set(f.detail,()=>reply({...device,isOwner:phase==='rights'?0:1}));
        f.handlers.set(path,async()=>{
          if(outcome==='hold'){await gate.promise;return reply(data);}
          if(outcome==='error')return failed();
          return reply(outcome==='empty'?null:phase==='rights'?{perms:'log',deviceId:8}:phase==='cache'?'{':{thingsModels:'invalid'});
        });
        const v=await f.start();
        Object.assign(v.form,{...device,deviceId:0});
        const attempt=v.save();
        await settle();
        const visible=f.hasSave();
        gate.resolve();await attempt;
        assert.equal(f.writes().length,0);assert.equal(visible,false);
        f.handlers.set(path,()=>reply(data));
        await v.load();gate.resolve();await settle();await v.save();
        assert.deepEqual(f.writes().map(c=>[c.method,body(c).deviceId]),[['put',7]]);
        assert.equal(f.clients.filter(c=>!c.closed).length,1);
      }finally{gate.resolve();f.m.unmount();}
    });
  }
}

test('R50 设备新增返回 ID 后缓存刷新失败，阻止重发并重读新 ID',async()=>{
  const f=await editor('device','deviceId=0');
  try{
    f.handlers.set('GET /iot/model/cache/9',failed);
    const v=await f.start();Object.assign(v.form,{...device,deviceId:0});
    await v.save();await settle();
    await v.save();
    assert.equal(f.writes().length,1);
    assert.equal(f.hasSave(),false);
    f.handlers.set('GET /iot/device/12',()=>reply({...device,deviceId:12}));
    f.handlers.set('GET /iot/model/cache/9',()=>reply('{}'));
    await v.load();await settle();await v.save();
    assert.deepEqual(f.writes().map(c=>[c.method,body(c).deviceId]),[['post',0],['put',12]]);
  }finally{f.m.unmount();}
});

test('R50 产品授权切换只更新已确认的目标，异步载入不触发写入',async()=>{
  const f=await editor('product'), gate=deferred<void>();
  f.handlers.set('GET /iot/category/shortlist',async()=>{await gate.promise;return reply([]);});
  f.handlers.set(f.detail,()=>reply({...product,isAuthorize:1}));
  try{
    const v=await f.start();
    assert.equal(f.writes().length,0);
    gate.resolve();await settle();
    assert.equal(f.writes().length,0);
    v.form.isAuthorize=0;
    await settle();
    assert.deepEqual(f.writes().map(c=>[c.method,body(c).productId]),[['put',9]]);
  }finally{gate.resolve();f.m.unmount();}
});

for(const kind of types){
  test('R50 '+kind+' 编辑丢失写权限后保存无请求',async()=>{
    const f=await editor(kind);
    try{
      const v=await f.start();
      f.s.user.permissions=['iot:device:add','iot:product:add','iot:'+kind+':query'];
      await settle();await v.save();
      assert.equal(f.hasSave(),false);
      assert.equal(f.writes().length,0);
    }finally{f.m.unmount();}
  });
  test('R50 '+kind+' 成功新增后重取权限不回到新增',async()=>{
    const f=await editor(kind,kind+'Id=0');
    try{
      const v=await f.start();
      Object.assign(v.form,{...f.source,[f.key]:0});
      await v.save();await settle();
      f.handlers.set('GET '+f.api+'/12',()=>reply({...f.source,[f.key]:12}));
      f.s.user.permissions=['iot:device:add','iot:product:add','iot:'+kind+':edit','iot:'+kind+':query'];
      await settle();
      assert.equal(v.form[f.key],12);
      await v.save();
      assert.deepEqual(f.writes().map(c=>[c.method,body(c)[f.key]]),[['post',0],['put',12]]);
    }finally{f.m.unmount();}
  });
  test('R50 '+kind+' 前一个目标的写入回执不替换新表单',async()=>{
    const f=await editor(kind), gate=deferred<void>();
    try{
      f.handlers.set('PUT '+f.api,async()=>{await gate.promise;return reply(1);});
      f.handlers.set('GET '+f.api+'/'+(f.id+1),()=>reply({...f.source,[f.key]:f.id+1}));
      const v=await f.start();
      const pending=v.save();await settle();
      await f.router.push('/fixture?'+f.key+'='+(f.id+1));await settle();
      gate.resolve();await pending;await settle();
      assert.equal(v.form[f.key],f.id+1);
      assert.deepEqual(f.writes().map(c=>[c.method,body(c)[f.key]]),[['put',f.id]]);
    }finally{gate.resolve();f.m.unmount();}
  });
}

for(const kind of types){
  test('R50 '+kind+' 只有新增权限时保留新增结果并提示无法查看',async()=>{
    const f=await editor(kind,kind+'Id=0');
    try{
      f.s.user.permissions=['iot:device:add','iot:product:add'];
      const v=await f.start();
      Object.assign(v.form,{...f.source,[f.key]:0});await v.save();await settle();
      assert.equal(f.hasSave(),false);
      assert.ok(f.m.text().includes(f.s.t('request.forbidden')));
      await v.save();
      assert.deepEqual(f.writes().map(c=>c.method),['post']);
      assert.equal(f.calls.some(c=>c.url===f.api+'/12'),false);
    }finally{f.m.unmount();}
  });
}
