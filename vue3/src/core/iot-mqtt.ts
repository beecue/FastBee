import { isDeviceOwner, isSharedDevice } from './device-access';
import {reactive,watch,inject,onBeforeUnmount,onDeactivated,type InjectionKey} from 'vue';
import type {Services} from './services';import {hasAnyPermission} from '../utils/security';import {entity,text,type Entity} from '../types/admin';
export interface MqttOptions{username:string;password:string;clientId:string;clean:boolean;keepalive:number;connectTimeout:number;reconnectPeriod:number;resubscribe:boolean;}
export interface MqttTransport{connected():boolean;onConnect(fn:()=>void):void;onMessage(fn:(topic:string,payload:string)=>void):void;onError(fn:()=>void):void;onClose(fn:()=>void):void;subscribe(topics:string[]):Promise<void>;unsubscribe(topics:string[]):Promise<void>;publish(topic:string,payload:string):Promise<void>;close():void;}
export type MqttFactory=(url:string,options:MqttOptions,authorized:()=>boolean)=>Promise<MqttTransport>;
export const MQTT_FACTORY:InjectionKey<MqttFactory>=Symbol('iot.mqtt');
export const MQTT_URL:InjectionKey<()=>string>=Symbol('iot.mqtt-url');
export const browserMqtt:MqttFactory=async(url,options,authorized)=>{const mqtt=(await import('mqtt/dist/mqtt.min.js')).default;if(!authorized())throw Error('Stale session');const client=mqtt.connect(url,options);return {connected:()=>client.connected,onConnect:fn=>{client.on('connect',fn);},onMessage:fn=>{client.on('message',(topic,payload)=>fn(topic,payload.toString()));},onError:fn=>{client.on('error',fn);},onClose:fn=>{client.on('close',fn);},subscribe:topics=>new Promise((resolve,reject)=>client.subscribe(topics,{qos:1},error=>error?reject(error):resolve())),unsubscribe:topics=>new Promise((resolve,reject)=>client.unsubscribe(topics,(error?:Error)=>error?reject(error):resolve())),publish:(topic,payload)=>new Promise((resolve,reject)=>client.publish(topic,payload,{qos:1,retain:false},error=>error?reject(error):resolve())),close(){client.options.reconnectPeriod=0;client.removeAllListeners();client.end(true);}};};
export function deviceTopics(devices:Entity[],mode:'list'|'detail'):string[]{return [...new Set(devices.flatMap(device=>{if(!text(device.serialNumber)||/[+#/]/.test(text(device.serialNumber))||!text(device.productId)||/[+#/]/.test(text(device.productId)))return [];return mode==='list'?['/+/'+text(device.serialNumber)+'/status/post']:['status/post','function/post','monitor/post','service/reply','ws/service'].map(suffix=>'/'+text(device.productId)+'/'+text(device.serialNumber)+'/'+suffix);} ))];}
function matches(filter:string,topic:string){const f=filter.split('/'),t=topic.split('/');return f.length===t.length&&f.every((value,index)=>value==='+'||value===t[index]);}
/** web令牌与原Topic保持；每次切页、切设备、改密或失效都会清理连接和重连。 */
export function createIotMqtt(s:Services,factory:MqttFactory,url:()=>string,permission:string,onPacket:(topic:string,data:unknown)=>void){
 const state=reactive({connected:false,error:'',connecting:false});let client:MqttTransport|undefined,ticket=0,epoch=0,topics:string[]=[],devices:Entity[]=[],mode:'list'|'detail'='detail',active=false;const pending=new Set<(error:Error)=>void>();
 const allowed=()=>!!s.user.token&&!s.user.needChangePwd&&hasAnyPermission(s.user.permissions,[permission]);
 function rejectPending(){for(const reject of pending)reject(Error(s.t('iot.mqttFailed')));pending.clear();}
 function stop(){active=false;ticket++;rejectPending();state.connected=false;state.connecting=false;const previous=client;client=undefined;if(previous){void previous.unsubscribe(topics).catch(()=>undefined);previous.close();}topics=[];}
 async function start(rows:Entity[],kind:'list'|'detail'='detail'){
  stop();devices=rows.map(row=>({...row}));mode=kind;if(!allowed())return;topics=deviceTopics(devices,mode);if(!topics.length)return;active=true;epoch=s.user.epoch;const version=++ticket;state.connecting=true;state.error='';
  const valid=()=>active&&version===ticket&&epoch===s.user.epoch&&allowed();
  try{const location=url();if(!/^wss?:\/\//.test(location))throw Error();const created=await factory(location,{username:'FastBee',password:s.user.token,clientId:'web-'+Math.random().toString(16).slice(2),clean:true,keepalive:60,connectTimeout:60000,reconnectPeriod:1000,resubscribe:false},valid);if(!valid()){created.close();return;}client=created;
   const subscribe=()=>{if(!valid())return;state.connected=true;state.connecting=false;void created.subscribe(topics).catch(()=>{if(valid()){state.error=s.t('iot.mqttSubscribeFailed');stop();}});};
   created.onConnect(subscribe);created.onClose(()=>{if(valid()){state.connected=false;rejectPending();}});created.onError(()=>{if(valid()){state.error=s.t('iot.mqttFailed');stop();}});
   created.onMessage((topic,payload)=>{if(!valid()||!topics.some(filter=>matches(filter,topic))||payload.length>1024*1024)return;const parts=topic.split('/');if(!devices.some(d=>text(d.productId)===parts[1]&&text(d.serialNumber)===parts[2]))return;try{onPacket(topic,JSON.parse(payload));}catch{if(valid())state.error=s.t('iot.mqttPayloadFailed');}});if(created.connected())subscribe();
  }catch{if(valid()){state.error=s.t('iot.mqttFailed');stop();}}
 }
 async function monitor(device:Entity,count:number,interval:number){if(!active||!allowed()||epoch!==s.user.epoch||!state.connected||!client||!devices.some(row=>text(row.deviceId)===text(device.deviceId)&&text(row.serialNumber)===text(device.serialNumber)&&text(row.productId)===text(device.productId)))throw Error(s.t('request.forbidden'));if(Number(device.status)!==3||!Number.isInteger(count)||count<0||count>300||!Number.isInteger(interval)||interval<500||interval>10000)throw Error(s.t('iot.invalidMonitor'));const transport=client;await new Promise<void>((resolve,reject)=>{pending.add(reject);transport.publish('/'+text(device.productId)+'/'+text(device.serialNumber)+'/monitor/get',JSON.stringify({count,interval})).then(()=>{pending.delete(reject);resolve();},error=>{pending.delete(reject);reject(error);});});}
 return {state,start,stop,monitor};
}
export function useIotMqtt(s:Services,permission:string,onPacket:(topic:string,data:unknown)=>void){
 const factory=inject(MQTT_FACTORY,browserMqtt);const location=inject(MQTT_URL,()=>{const configured=import.meta.env.VITE_APP_MQTT_SERVER_URL;if(configured)return configured;return window.location.protocol==='http:'?'ws://'+window.location.hostname+':8083/mqtt':'wss://'+window.location.hostname+'/mqtt';});const mqtt=createIotMqtt(s,factory,location,permission,onPacket);
 watch(()=>[s.user.epoch,s.user.token,s.user.needChangePwd,s.user.permissions.join('|')],mqtt.stop);onDeactivated(mqtt.stop);onBeforeUnmount(mqtt.stop);return mqtt;
}
export interface DeviceContext{device:Entity;model:Entity;packet:{topic:string;data:unknown;revision:number};mqtt:ReturnType<typeof createIotMqtt>;}
export const DEVICE_CONTEXT:InjectionKey<DeviceContext>=Symbol('iot.device');
export function sharedPermission(_s: Services, device: Entity, permission: string) {
  if (isDeviceOwner(device)) return true;
  if (!permission || !isSharedDevice(device)) return false;
  if (Array.isArray(device.userPerms)) return device.userPerms.includes(permission);
  return typeof device.userPerms === 'string' && device.userPerms.split(',').includes(permission);
}
