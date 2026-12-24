import * as areaData from 'element-china-area-data/dist/app.commonjs.js';
import {text,type Entity} from '../types/admin';
import {copy} from './iot';
// Vite 预构建会展开此 CommonJS 包的命名导出，Node 则将其放在 default 下。
const { regionData, CodeToText } = areaData.default ?? areaData;
export {regionData};
/** 使用旧锁定版全量地域数据，名称路径和编号前缀沿用旧页面。 */
export function generationPayload(form:Entity):Entity|undefined {
 const city=Array.isArray(form.city)?form.city.map(text):[];
 let nodes=regionData;
 if(city.length!==3)return;
 for(const code of city){const found=nodes.find(node=>node.value===code);if(!found)return;nodes=found.children??[];}
 if(!/^\d{3}$/.test(text(form.deviceType))||!/^\d{3}$/.test(text(form.channelType)))return;
 const count=Number(form.createNum);if(!Number.isInteger(count)||count<1||count>10)return;
 return {...copy(form),citycode:city.map(code=>CodeToText[code]).join('/'),deviceSipId:city[2]+'0000'+text(form.deviceType)+'0',channelSipId:city[2]+'0000'+text(form.channelType)+'0'};
}
export function videoChannel(row:Entity){return ['111','112','118','131','132'].includes(text(row.channelSipId).substring(10,13));}
export function ipv4(value:unknown){return /^\d{1,3}(\.\d{1,3}){3}$/.test(text(value))&&text(value).split('.').every(part=>Number(part)<=255);}
export function port(value:unknown,allowZero=true){return /^\d+$/.test(text(value))&&Number(value)>=(allowZero?0:1)&&Number(value)<=65535;}
