import {entity,entities,text,type Entity} from '../types/admin';import {copy,objectValue} from './iot';
export const dataTypes=['integer','decimal','string','bool','enum','array','object'];
export function defaultSpecs():Entity{return {min:0,max:100,step:1,unit:'',maxLength:1024,enumList:[{value:'',text:''}],arrayType:'integer',arrayCount:5,showWay:'select',params:[]};}
export function modelForm(value:Entity):Entity{const result=copy(value),specs={...defaultSpecs(),...objectValue(result.specs)};const prefix=text(result.identifier)+'_';specs.params=entities(specs.params).map(param=>({...param,id:text(param.id).startsWith(prefix)?text(param.id).slice(prefix.length):param.id}));result.specs=specs;result.datatype=result.datatype??specs.type??'integer';return result;}
export function validateSpec(type:string,spec:Entity,invalid:()=>never):void{
 if(!dataTypes.includes(type))invalid();
 if(type==='integer'||type==='decimal'){const min=Number(spec.min??0),max=Number(spec.max??100),step=Number(spec.step??1);if(!Number.isFinite(min)||!Number.isFinite(max)||!Number.isFinite(step)||min>max||step<=0||(type==='integer'&&(!Number.isInteger(min)||!Number.isInteger(max)||!Number.isInteger(step))))invalid();}
 if(type==='string'&&(!Number.isInteger(Number(spec.maxLength??1024))||Number(spec.maxLength??1024)<1))invalid();
 if(type==='enum'){const list=entities(spec.enumList);if(list.length>0&&text(list[0]?.text)){if(list.some(item=>text(item.value)===''||text(item.text)==='')||new Set(list.map(item=>text(item.value))).size!==list.length)invalid();}}
 if(type==='array'){if(!['integer','decimal','string','object'].includes(text(spec.arrayType))||!Number.isInteger(Number(spec.arrayCount??5))||Number(spec.arrayCount??5)<1)invalid();}
 if(type==='object'||(type==='array'&&spec.arrayType==='object')){const params=entities(spec.params);if(!params.length||new Set(params.map(p=>text(p.id))).size!==params.length)invalid();for(const param of params){if(!/^[A-Za-z_][A-Za-z0-9_]*$/.test(text(param.id))||!text(param.name).trim())invalid();const nested=objectValue(param.datatype);validateSpec(text(nested.type),nested,invalid);}}
}
export function serializeSpec(type:string,source:Entity,identifier='',t:(key:string)=>string=(key=>key)):Entity{
 const spec=copy(source),result:Entity={...spec,type};
 if(type==='integer'||type==='decimal'){result.min=Number(spec.min??0);result.max=Number(spec.max??100);result.unit=spec.unit??'';result.step=Number(spec.step??1);}
 else if(type==='string')result.maxLength=Number(spec.maxLength??1024);
 else if(type==='bool'){result.falseText=spec.falseText||t('iot.falseText');result.trueText=spec.trueText||t('iot.trueText');}
 else if(type==='enum'){result.showWay=spec.showWay??'select';result.enumList=entities(spec.enumList).length&&text(entities(spec.enumList)[0]?.text)?spec.enumList:[{value:'0',text:t('iot.optionZero')},{value:'1',text:t('iot.optionOne')}];}
 else if(type==='array'){result.arrayType=spec.arrayType??'integer';result.arrayCount=Number(spec.arrayCount??5);}
 if(type==='object'||(type==='array'&&result.arrayType==='object'))result.params=entities(spec.params).map(param=>({...param,id:identifier+'_'+text(param.id)}));
 // 旧类型中无关编辑辅助字段不进入specs；未知业务扩展字段保留。
 const relevant:Record<string,string[]>={integer:['min','max','unit','step'],decimal:['min','max','unit','step'],string:['maxLength'],bool:['falseText','trueText'],enum:['showWay','enumList'],array:['arrayType','arrayCount',...(result.arrayType==='object'?['params']:[])],object:['params']};
 const known=['min','max','unit','step','maxLength','falseText','trueText','showWay','enumList','arrayType','arrayCount','params'];for(const key of known)if(!relevant[type]?.includes(key))delete result[key];return result;
}
export function serializeModel(form:Entity,t:(key:string)=>string):Entity{const result=copy(form),type=text(result.datatype),spec=entity(result.specs),invalid=():never=>{throw Error(t('iot.invalidSpec'));};if(!text(result.modelName??result.templateName).trim()||!/^[A-Za-z_][A-Za-z0-9_]*$/.test(text(result.identifier)))invalid();validateSpec(type,spec,invalid);if(Number(result.isChart)===1&&!['integer','decimal'].includes(type))invalid();result.specs=JSON.stringify(serializeSpec(type,spec,text(result.identifier),t));if(Number(result.type)!==1){result.isMonitor=0;result.isChart=0;}return result;}
export function modelDefaults(name:'modelName'|'templateName'):Entity{return {[name]:'',identifier:'',modelOrder:0,type:1,datatype:'integer',isChart:1,isHistory:1,isMonitor:1,isReadonly:1,isSharePerm:1,specs:defaultSpecs()};}
export function runtimeItems(model:Entity):Entity[]{const flat=entities(model.thingsModels);return flat.length?flat:[...entities(model.properties).map(row=>({type:1,...row})),...entities(model.functions).map(row=>({type:2,...row})),...entities(model.events).map(row=>({type:3,...row}))];}
export function runtimeChildren(model:Entity,expandPrimitiveArrays=false):Entity[]{
 const datatype=entity(model.datatype);
 if(datatype.type==='object')return entities(datatype.params);
 if(datatype.type!=='array')return [];
 const groups=Array.isArray(datatype.arrayParams)?datatype.arrayParams:[];
 if(datatype.arrayType==='object')return groups.flatMap((row,index)=>entities(row).map(param=>{
  const id=text(param.id).replace(/^array_\d{2}_/,'');
  return {...param,id:'array_'+String(index).padStart(2,'0')+'_'+id,runtimeArrayId:id,runtimeArrayIndex:index,runtimeArrayCount:Number(datatype.arrayCount??groups.length)};
 }));
 if(!expandPrimitiveArrays)return [];
 const count=Number(datatype.arrayCount);if(!Number.isSafeInteger(count)||count<1)return [];
 const values=text(model.value).split(','),shadows=text(model.shadow).split(',');
 return Array.from({length:count},(_,index)=>({...model,id:'array_'+String(index).padStart(2,'0')+'_'+text(model.id),name:text(model.name)+' '+(index+1),value:values[index]??'',shadow:shadows[index]??'',datatype:{type:datatype.arrayType},runtimeArrayId:model.id,runtimeArrayIndex:index,runtimeArrayCount:count}));
}

/** 接收既有 ThingsModelSimpleItem 的 value；类型按物模型核对，不从消息采纳权限或元数据。 */
function reportedScalar(spec:Entity,value:unknown):{value:string|number;shadow:string|number}|undefined{
 if(typeof value!=='string'&&typeof value!=='number')return;
 const type=text(spec.type);
 if(type==='integer'||type==='decimal'){
  const number=Number(value);if(text(value).trim()===''||!Number.isFinite(number)||(type==='integer'&&!Number.isInteger(number)))return;
  return {value,shadow:number};
 }
 if(type==='bool'){if(text(value)!=='0'&&text(value)!=='1')return;return {value,shadow:text(value)};}
 if(type==='enum'){if(!entities(spec.enumList).some(option=>text(option.value)===text(value)))return;return {value,shadow:value};}
 if(type==='string'){if(text(value).length>Number(spec.maxLength??1024))return;return {value,shadow:value};}
}
/** 保留根数组CSV及 array_00_ 单项协议。返回本包实际更新的标识，供运行控件和监测曲线共用。 */
export function applyRuntimeUpdates(targets:Entity[],updates:Entity[]):Set<string>{
 const changed=new Set<string>();
 const assign=(target:Entity,value:unknown)=>{const parsed=reportedScalar(entity(target.datatype),value);if(!parsed)return false;target.value=parsed.value;target.shadow=parsed.shadow;changed.add(text(target.id));return true;};
 for(const update of updates){
  const id=text(update.id);if(!id||update.value===undefined||update.value===null)continue;
  const target=targets.find(row=>text(row.id)===id);
  if(target){
   const spec=entity(target.datatype);
   if(spec.type==='array'&&spec.arrayType!=='object'){
    const parts=typeof update.value==='string'?update.value.split(','):[],count=Number(spec.arrayCount);
    if(parts.length!==count||!parts.every(value=>reportedScalar({type:spec.arrayType},value)))continue;
    target.value=update.value;target.shadow=update.value;changed.add(id);
   }else assign(target,update.value);
   continue;
  }
  const match=/^array_(\d{2})_(.+)$/.exec(id);
  if(match){
   const root=targets.find(row=>text(row.id)===match[2]&&entity(row.datatype).type==='array'&&entity(row.datatype).arrayType!=='object');
   if(!root)continue;const spec=entity(root.datatype),index=Number(match[1]),count=Number(spec.arrayCount),parsed=reportedScalar({type:spec.arrayType},update.value);
   if(!parsed||!Number.isSafeInteger(count)||index>=count)continue;
   for(const key of ['value','shadow']){const previous=text(root[key]).split(',');const items=Array.from({length:count},(_,position)=>previous[position]??'');items[index]=text(parsed.value);root[key]=items.join(',');}
   changed.add(text(root.id));continue;
  }
  const group=targets.filter(row=>text(row.runtimeArrayId)===id),count=Number(group[0]?.runtimeArrayCount),parts=typeof update.value==='string'?update.value.split(','):[];
  if(!group.length||parts.length!==count||group.length!==count||!group.every(row=>reportedScalar(entity(row.datatype),parts[Number(row.runtimeArrayIndex)])))continue;
  for(const row of group)assign(row,parts[Number(row.runtimeArrayIndex)]);
 }
 return changed;
}
