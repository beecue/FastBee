import ts from 'typescript';
import { readFile, readdir } from 'node:fs/promises';
import { resolve, relative, sep } from 'node:path';
const root = resolve(import.meta.dirname, '..');
const failures: string[] = [];
function keys(source: string, filename: string): Set<string> {
  const ast = ts.parseJsonText(filename, source), result = new Set<string>();
  function walk(node: ts.Node, prefix: string) {
    if (ts.isObjectLiteralExpression(node)) {
      const siblings = new Set<string>();
      for (const property of node.properties) {
        if (!ts.isPropertyAssignment(property) || !ts.isStringLiteral(property.name)) continue;
        const name = property.name.text, key = prefix ? prefix + '.' + name : name;
        if (siblings.has(name)) failures.push(filename + ': duplicate ' + key);
        siblings.add(name);
        if (ts.isStringLiteral(property.initializer)) { result.add(key); if (!property.initializer.text.trim()) failures.push(filename + ': blank ' + key); }
        else walk(property.initializer, key);
      }
    } else ts.forEachChild(node, child => walk(child, prefix));
  }
  walk(ast, '');
  return result;
}
const zh = keys(await readFile(resolve(root,'src/lang/zh-CN.json'),'utf8'),'zh-CN.json');
const en = keys(await readFile(resolve(root,'src/lang/en-US.json'),'utf8'),'en-US.json');
for (const key of zh) if (!en.has(key)) failures.push('Missing en-US: ' + key);
for (const key of en) if (!zh.has(key)) failures.push('Missing zh-CN: ' + key);
async function files(directory: string): Promise<string[]> { const entries = await readdir(directory,{withFileTypes:true}); return (await Promise.all(entries.map(entry => entry.isDirectory() ? files(resolve(directory,entry.name)) : Promise.resolve([resolve(directory,entry.name)])))).flat(); }
let references = 0, metadataReferences = 0;
function metadata(value: unknown, filename: string): void {
  if (Array.isArray(value)) { value.forEach(item => metadata(item,filename)); return; }
  if (!value || typeof value !== 'object') return;
  const object = value as Record<string, unknown>;
  for (const [name,item] of Object.entries(object)) {
    if (['label','labelKey','title'].includes(name) && object.rawLabel !== true && typeof item === 'string' && /^[\w-]+(?:\.[\w-]+)+$/.test(item)) {
      metadataReferences++; if (!zh.has(item)) failures.push(relative(root,filename) + ': missing ' + item);
    } else metadata(item,filename);
  }
}
for (const filename of await files(resolve(root,'src'))) {
  if (filename.endsWith('.json') && !filename.startsWith(resolve(root,'src/lang')+sep)) { metadata(JSON.parse(await readFile(filename,'utf8')),filename); continue; }
  if (!/\.(ts|vue)$/.test(filename)) continue;
  const source = await readFile(filename,'utf8');
  for (const match of source.matchAll(/\bt\(\s*['"]([\w.-]+)['"](?!\s*\+)/g)) {
    const key = match[1]; if (!key || key.endsWith('.')) continue;
    references++; if (!zh.has(key)) failures.push(relative(root,filename) + ': missing ' + key);
  }
}
if (failures.length) { console.error(failures.join('\n')); process.exitCode = 1; }
else console.log(JSON.stringify({ result:'PASS',languages:['zh-CN','en-US'],keys:zh.size,staticReferences:references,metadataReferences,duplicates:0,missing:0,scope:'完整src资源、TS/Vue字面量及JSON元数据引用；动态菜单/业务数据和浏览器展示另验' }));
