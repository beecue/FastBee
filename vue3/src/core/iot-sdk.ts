import type { InjectionKey } from 'vue';
export interface CodeEditorPort {value():string;setValue(value:string):void;readonly(value:boolean):void;destroy():void;}
export type CodeEditorFactory=(host:HTMLTextAreaElement,options:{value:string;json:boolean;language?:'javascript'|'groovy';readonly:boolean;change(value:string):void})=>Promise<CodeEditorPort>;
export const CODE_EDITOR:InjectionKey<CodeEditorFactory>=Symbol('iot.code-editor');
export const defaultCodeEditor:CodeEditorFactory=async(host,options)=>{
 const cm=(await import('codemirror')).default;if(options.language==='groovy')await import('codemirror/mode/groovy/groovy');else await import('codemirror/mode/javascript/javascript');
 if(options.json){await import('codemirror/addon/fold/foldcode');await import('codemirror/addon/fold/brace-fold');await import('codemirror/addon/fold/foldgutter');}
 const editor=cm.fromTextArea(host,{value:options.value,mode:options.json?{name:'javascript',json:true}:options.language==='groovy'?'text/x-groovy':'javascript',lineNumbers:true,foldGutter:options.json,gutters:options.json?['CodeMirror-linenumbers','CodeMirror-foldgutter']:['CodeMirror-linenumbers'],lineWrapping:true,readOnly:options.readonly,indentUnit:2,tabSize:2});editor.setValue(options.value);
 const change=()=>options.change(editor.getValue());editor.on('change',change);
 return {value:()=>editor.getValue(),setValue:value=>{if(editor.getValue()!==value)editor.setValue(value);},readonly:value=>editor.setOption('readOnly',value),destroy:()=>{editor.off('change',change);editor.toTextArea();}};
};
export type QrFactory=(value:string)=>Promise<string>;
export const QR_FACTORY:InjectionKey<QrFactory>=Symbol('iot.qr');
export const defaultQr:QrFactory=async value=>(await import('qrcode')).toDataURL(value,{width:240,margin:2});

/** 显式复制沿浏览器剪贴板；普通HTTP部署回退到原生选择复制，始终移除临时控件。 */
export async function copyBrowserText(value:string):Promise<void>{if(typeof navigator!=='undefined'&&navigator.clipboard?.writeText){await navigator.clipboard.writeText(value);return;}if(typeof document==='undefined')throw Error('Clipboard unavailable');const area=document.createElement('textarea');area.value=value;area.setAttribute('readonly','');area.style.position='fixed';area.style.opacity='0';document.body.appendChild(area);try{area.select();if(!document.execCommand('copy'))throw Error('Clipboard unavailable');}finally{area.remove();}}
