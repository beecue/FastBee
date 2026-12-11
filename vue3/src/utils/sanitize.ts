import createDOMPurify from 'dompurify';
const purifier = typeof window !== 'undefined' ? createDOMPurify(window) : undefined;
const CSS_PROPERTIES = new Set(['color','background-color','font-size','font-weight','font-style','font-family','line-height','text-align','text-decoration','white-space','vertical-align','width','height','margin-left']);
if (purifier) purifier.addHook('uponSanitizeAttribute', (_node,data) => {
  if (data.attrName === 'style') {
    data.attrValue = data.attrValue.split(';').map(rule => {
      const colon = rule.indexOf(':'), property = rule.slice(0,colon).trim().toLowerCase(), value = rule.slice(colon + 1).trim();
      return colon > 0 && CSS_PROPERTIES.has(property) && !/url|expression|@|\\|[\u0000-\u001f<>]/i.test(value) ? property + ':' + value : '';
    }).filter(Boolean).join(';');
    if (!data.attrValue) data.keepAttr = false;
  }
  if (data.attrName === 'src' && /^data:/i.test(data.attrValue) && !/^data:image\/(?:png|jpeg|gif|webp);base64,/i.test(data.attrValue)) data.keepAttr = false;
});
export function escapeHtml(value: unknown): string {
  return String(value ?? '').replace(/&/g,'&amp;').replace(/</g,'&lt;').replace(/>/g,'&gt;').replace(/"/g,'&quot;').replace(/'/g,'&#39;');
}
export function sanitizeRichText(value: unknown): string {
  if (!purifier) return escapeHtml(value);
  return purifier.sanitize(String(value ?? ''), { ALLOWED_TAGS:['a','b','blockquote','br','code','div','em','h1','h2','h3','h4','h5','h6','hr','i','img','li','ol','p','pre','s','span','strong','u','ul','table','tr','td','th','tbody'], ALLOWED_ATTR:['href','src','alt','title','width','height','style','class','target','rel'], ALLOW_DATA_ATTR:false,FORBID_TAGS:['svg','math','iframe','script','style','object','embed'] }).replace(/<a\b([^>]*?)target="_blank"([^>]*?)>/gi,'<a$1target="_blank" rel="noopener noreferrer"$2>');
}
