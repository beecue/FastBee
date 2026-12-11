import {entity,entities,text,type Entity} from '../types/admin';
export function historyTable(source:Entity[]):Entity[]{return source.map(row=>{const [time,values]=Object.entries(row)[0]??['',[]];const result:Entity={time};for(const value of entities(values))for(const [key,item] of Object.entries(value))result[key]=item;return result;});}
export function historySeries(rows:Entity[],models:Entity[]){const keys=new Set(rows.flatMap(row=>Object.keys(row).filter(key=>key!=='time')));return [...keys].map(key=>({name:text(models.find(model=>text(model.id??model.identifier)===key)?.modelName??models.find(model=>text(model.id??model.identifier)===key)?.name??key),data:rows.map(row=>row[key]===null||row[key]===undefined||row[key]===''?null:Number.isFinite(Number(row[key]))?Number(row[key]):null)}));}
export function localTimestamp(date:Date):string{const part=(value:number)=>String(value).padStart(2,'0');return date.getFullYear()+'-'+part(date.getMonth()+1)+'-'+part(date.getDate())+' '+part(date.getHours())+':'+part(date.getMinutes())+':'+part(date.getSeconds());}

/** 按缓存物模型显示日志；保留布尔/枚举、单位和嵌套索引，输出交给 Vue 文本插值。 */
export function eventLogValue(model:Entity,row:Entity,t:(key:string)=>string):string{
 const type=Number(row.logType);if(type===4)return t('iot.logUpgrade');if(type===5)return t('iot.deviceStatus.3');if(type===6)return t('iot.deviceStatus.4');
 const group=type===1?'properties':type===2?'functions':type===3?'events':'';if(!group)return '';const id=text(row.identify),match=/^array_(\d{2})_(.+)$/.exec(id),realId=match?.[2]??id;
 let item:Entity|undefined,parent='',index=match?Number(match[1])+1:undefined;
 for(const root of entities(model[group])){const datatype=entity(root.datatype);if(text(root.id)===id){item=root;break;}if(datatype.type==='object'||(datatype.type==='array'&&datatype.arrayType==='object')){const child=entities(datatype.params).find(value=>text(value.id)===realId);if(child){item=child;parent=text(root.name);break;}}else if(match&&datatype.type==='array'&&text(root.id)===realId){item={...root,datatype:{...datatype,type:datatype.arrayType}};parent=t('iot.type.array');break;}}
 if(!item)return type===3?text(row.logValue):'';const datatype=entity(item.datatype);let value=row.logValue;if(datatype.type==='bool'&&(text(value)==='0'||text(value)==='1'))value=datatype[text(value)==='1'?'trueText':'falseText']??value;else if(datatype.type==='enum')value=entities(datatype.enumList).find(option=>text(option.value)===text(value))?.text??value;
 return (parent?'['+parent+(index??'')+'] ':'')+text(item.name)+'： '+text(value)+(datatype.unit===undefined?'':' '+text(datatype.unit));
}
