import type { InjectionKey } from 'vue';
export type CodeLanguage='javascript'|'groovy'|'sql'|'mysql'|'json';
export interface CodeEditorPort {value():string;setValue(value:string):void;readonly(value:boolean):void;destroy():void;resize?(width:string,height:string):void;format?():void;}
export type CodeEditorFactory=(host:HTMLTextAreaElement,options:{value:string;json:boolean;language?:CodeLanguage;readonly:boolean;width?:string;height?:string;change(value:string):void})=>Promise<CodeEditorPort>;
export const CODE_EDITOR:InjectionKey<CodeEditorFactory>=Symbol('iot.code-editor');
export const defaultCodeEditor:CodeEditorFactory=async(host,options)=>{
 const cm=(await import('codemirror')).default;
 if(options.language==='groovy')await import('codemirror/mode/groovy/groovy');
 else if(options.language==='sql'||options.language==='mysql')await import('codemirror/mode/sql/sql');
 else await import('codemirror/mode/javascript/javascript');
 await import('codemirror/addon/fold/foldcode');await import('codemirror/addon/fold/brace-fold');await import('codemirror/addon/fold/foldgutter');
 await import('codemirror/addon/edit/matchbrackets');await import('codemirror/addon/edit/closebrackets');
 const mode=options.json?{name:'javascript',json:true}:options.language==='groovy'?'text/x-groovy':options.language==='mysql'?'text/x-mysql':options.language==='sql'?'text/x-sql':'javascript';
 const editor=cm.fromTextArea(host,{value:options.value,mode,lineNumbers:true,foldGutter:true,gutters:['CodeMirror-linenumbers','CodeMirror-foldgutter'],lineWrapping:true,readOnly:options.readonly,indentUnit:2,tabSize:2,matchBrackets:true,autoCloseBrackets:true});
 editor.setSize(options.width??'100%',options.height??'320px');editor.setValue(options.value);
 const change=()=>options.change(editor.getValue());editor.on('change',change);
 return {value:()=>editor.getValue(),setValue:value=>{if(editor.getValue()!==value)editor.setValue(value);},readonly:value=>editor.setOption('readOnly',value),resize:(width,height)=>{editor.setSize(width,height);editor.refresh();},format:()=>{if(!editor.getOption('readOnly'))editor.operation(()=>{for(let line=0;line<=editor.lastLine();line++)editor.indentLine(line,'smart');});},destroy:()=>{editor.off('change',change);editor.toTextArea();}};
};
export type QrFactory=(value:string)=>Promise<string>;
export const QR_FACTORY:InjectionKey<QrFactory>=Symbol('iot.qr');
export const defaultQr:QrFactory=async value=>(await import('qrcode')).toDataURL(value,{width:240,margin:2});

/** 显式复制沿浏览器剪贴板；普通HTTP部署回退到原生选择复制，始终移除临时控件。 */
export async function copyBrowserText(value:string):Promise<void>{if(typeof navigator!=='undefined'&&navigator.clipboard?.writeText){await navigator.clipboard.writeText(value);return;}if(typeof document==='undefined')throw Error('Clipboard unavailable');const area=document.createElement('textarea');area.value=value;area.setAttribute('readonly','');area.style.position='fixed';area.style.opacity='0';document.body.appendChild(area);try{area.select();if(!document.execCommand('copy'))throw Error('Clipboard unavailable');}finally{area.remove();}}
