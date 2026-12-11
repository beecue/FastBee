import { read,write,utils } from 'xlsx';
import JSZip from 'jszip';
import { entity,text,type Entity } from '../types/admin';
export interface LanguageColumn { language:string; country:string; }
function flatten(source:Entity,prefix=''):Record<string,string>{const out:Record<string,string>={};for(const [key,value] of Object.entries(source)){const name=prefix?prefix+'.'+key:key;if(typeof value==='string')out[name]=value;else if(value&&typeof value==='object'&&!Array.isArray(value))Object.assign(out,flatten(entity(value),name));}return out;}
function safePath(path:string){return path.split('.').every(part=>part&&!['__proto__','prototype','constructor'].includes(part));}
function set(target:Entity,path:string,value:string){if(!safePath(path))throw Error('admin.invalidWorkbook');const parts=path.split('.');let cursor=target;for(const part of parts.slice(0,-1)){if(!cursor[part])cursor[part]={};cursor=entity(cursor[part]);}cursor[parts.at(-1)!]=value;}
/** 工作表保留模块维度及原语言列，输出单元格为文字，不执行公式。 */
export function exportLanguageWorkbook(messages:Entity,languages:LanguageColumn[]):ArrayBuffer{
  const workbook=utils.book_new(),maps=new Map(languages.map(language=>[language.language,flatten(entity(messages[language.language]))])),keys=new Set([...maps.values()].flatMap(map=>Object.keys(map))),modules=new Set([...keys].map(key=>key.split('.')[0]!));
  for(const module of modules){const rows=[['键值',...languages.map(language=>language.country)],...[...keys].filter(key=>key.startsWith(module+'.')).map(key=>[key,...languages.map(language=>maps.get(language.language)?.[key]??'')])];utils.book_append_sheet(workbook,utils.aoa_to_sheet(rows),module.slice(0,31).replace(/[\[\]*?:/\\]/g,'_'));}
  return write(workbook,{type:'array',bookType:'xlsx'}) as ArrayBuffer;
}
export function importLanguageWorkbook(buffer:ArrayBuffer,languages:LanguageColumn[]):Map<string,Entity>{
  if(buffer.byteLength>5*1024*1024)throw Error('admin.invalidWorkbook');const workbook=read(buffer,{type:'array',cellFormula:false,cellHTML:false,sheetRows:10001}),result=new Map<string,Entity>();
  if(workbook.SheetNames.length>100)throw Error('admin.invalidWorkbook');
  for(const name of workbook.SheetNames){const rows=utils.sheet_to_json<string[]>(workbook.Sheets[name]!,{header:1,raw:false,defval:''});if(rows.length>10000)throw Error('admin.invalidWorkbook');const header=rows.shift()??[];
    const columns=header.map((label,index)=>({index,language:languages.find(language=>language.country===label||language.language===label)?.language})).filter(item=>item.index>0&&item.language);
    if(!columns.length)throw Error('admin.invalidWorkbook');
    for(const row of rows){const key=text(row[0]);if(!key)continue;if(!safePath(key))throw Error('admin.invalidWorkbook');for(const column of columns){const language=column.language!,target=result.get(language)??{};set(target,key,text(row[column.index]));result.set(language,target);}}
  }
  return result;
}
export async function languageZip(messages:Map<string,Entity>):Promise<Uint8Array>{const zip=new JSZip();for(const [language,source] of messages){if(!/^[A-Za-z]{2,3}(?:-[A-Za-z0-9]{2,8})*$/.test(language))throw Error('admin.invalidWorkbook');zip.file(language+'.json',JSON.stringify(source,null,2));for(const [module,value] of Object.entries(source)){if(!/^[\w-]+$/.test(module))throw Error('admin.invalidWorkbook');zip.file(language+'/'+module+'.json',JSON.stringify({[module]:value},null,2));}}return zip.generateAsync({type:'uint8array'});}
