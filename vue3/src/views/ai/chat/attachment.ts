// 开源版的模型接收文字。文件在本机解码，发送前不上传，不产生可公开访问的文件地址。
export const textFormats = ['txt', 'md', 'csv', 'json', 'jsonl', 'log', 'xml', 'yaml', 'yml', 'tsv'];
export const messageLimit = 16000;
export type Attachment = { name: string; text: string };

export function composeMessage(question: string, files: Attachment[]) {
  return [question, ...files.map(file => '--- ' + file.name + ' ---\n' + file.text)].filter(Boolean).join('\n\n');
}

export async function readAttachment(file: File): Promise<Attachment> {
  const suffix = file.name.split('.').pop()?.toLowerCase();
  if (!file.name.includes('.') || !suffix || !textFormats.includes(suffix)) throw Error('copilot.fileType');
  if (file.size > messageLimit * 4) throw Error('copilot.tooLong');
  let text: string;
  try {
    text = new TextDecoder('utf-8', { fatal: true }).decode(await file.arrayBuffer());
  } catch { throw Error('copilot.fileEncoding'); }
  if (!text.trim() || /[\x00-\x08\x0b\x0c\x0e-\x1f]/.test(text)) throw Error('copilot.fileEncoding');
  if (text.length > messageLimit) throw Error('copilot.tooLong');
  return { name: file.name.replace(/[\x00-\x1f\x7f]/g, ' '), text };
}
