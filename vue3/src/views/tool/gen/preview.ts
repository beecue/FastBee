// 返回原文切片，模板只创建文本节点。长文件保留完整原文并限制着色节点数。
export function previewTokens(source: string) {
  const tokens: { kind: string; value: string }[] = [];
  const pattern = /(<!--[\s\S]*?(?:-->|$)|\/\*[\s\S]*?(?:\*\/|$)|\/\/[^\n]*|--[^\n]*)|("(?:\\.|[^"\\\n])*"|'(?:\\.|[^'\\\n])*')|(<\/?[\w:-]+|@\w+|\b(?:class|public|private|protected|static|final|package|import|export|default|extends|implements|interface|void|return|if|else|for|while|new|this|let|var|function|const|async|await|select|from|where|insert|update|delete|into|values|create|table|alter|set|null|true|false)\b)|(\b\d+(?:\.\d+)?\b)/gi;
  let offset = 0;
  for (const match of source.slice(0, 100000).matchAll(pattern)) {
    const start = match.index!;
    if (start > offset) tokens.push({ kind: '', value: source.slice(offset, start) });
    const kind = match[1] ? 'comment' : match[2] ? 'literal' : match[3] ? 'keyword' : 'number';
    tokens.push({ kind, value: match[0] });
    offset = start + match[0].length;
    if (tokens.length >= 4000) break;
  }
  if (offset < source.length) tokens.push({ kind: '', value: source.slice(offset) });
  return tokens;
}
