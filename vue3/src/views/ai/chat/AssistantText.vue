<script setup lang="ts">
import { computed } from 'vue';

const props = defineProps<{ text: string }>();

type Part = { tag: 'span' | 'strong' | 'code'; text: string };
type Block = { tag: 'p' | 'h4' | 'ul' | 'ol' | 'pre'; start?: number; rows: Part[][] };

function inline(line: string): Part[] {
  const parts: Part[] = [];
  let cursor = 0;
  // 分隔符不能出现在内容中，不解析嵌套标记、链接或 HTML。
  for (const match of line.matchAll(/`[^`\n]+`|\*\*[^*\n]+\*\*/g)) {
    if (cursor < match.index) parts.push({ tag: 'span', text: line.slice(cursor, match.index) });
    const token = match[0];
    parts.push(token.startsWith('`')
      ? { tag: 'code', text: token.slice(1, -1) }
      : { tag: 'strong', text: token.slice(2, -2) });
    cursor = match.index + token.length;
  }
  if (cursor < line.length) parts.push({ tag: 'span', text: line.slice(cursor) });
  return parts;
}

// 超长或标记过多时保留完整原文，限制单条消息创建的 DOM 节点数。
const blocks = computed(() => {
  if (props.text.length > 65536) return null;
  const lines = props.text.split(/\r\n?|\n/, 513);
  if (lines.length > 512) return null;
  const result: Block[] = [];
  let group: Block | undefined;
  let count = 0;
  for (let i = 0; i < lines.length; i++) {
    const line = lines[i].trim();
    if (!line) {
      group = undefined;
      continue;
    }
    if (line.startsWith('```')) {
      const from = i + 1;
      while (++i < lines.length && lines[i].trim() !== '```') { /* 保留代码缩进 */ }
      result.push({ tag: 'pre', rows: [[{ tag: 'code', text: lines.slice(from, i).join('\n') }]] });
      group = undefined;
      continue;
    }

    const marker = /^(#{1,6}|[-+*]|(\d{1,9})[.)])\s+/.exec(line);
    const tag = !marker ? 'p' : marker[1][0] === '#' ? 'h4' : marker[2] ? 'ol' : 'ul';
    if (!group || group.tag !== tag || tag === 'h4') {
      group = { tag, rows: [], start: tag === 'ol' ? Number(marker?.[2]) : undefined };
      result.push(group);
    }
    const parts = inline(line.slice(marker?.[0].length ?? 0));
    count += parts.length;
    if (count > 1024) return null;
    group.rows.push(parts);
  }
  return result;
});
</script>

<template>
  <div class="assistant-text">
    <template v-if="blocks">
      <component :is="block.tag" v-for="(block, index) in blocks" :key="index" :start="block.start">
        <component :is="block.tag === 'ul' || block.tag === 'ol' ? 'li' : 'span'" v-for="(row, i) in block.rows" :key="i">
          <component :is="part.tag" v-for="(part, j) in row" :key="j">{{ part.text }}</component>
        </component>
      </component>
    </template>
    <span v-else>{{ text }}</span>
  </div>
</template>

<style scoped>
.assistant-text { min-width:0; max-width:100%; white-space:normal; overflow-wrap:anywhere; line-height:1.8; text-align:start }
p, h4, ul, ol, pre { margin:0 }
.assistant-text > * + * { margin-top:.65em }
.assistant-text > span, p > span, h4 > span, li { white-space:pre-wrap }
p > span { display:block }
h4 { font-size:1.05em }
ul, ol { padding-inline-start:1.8em }
ul { list-style:disc }
ol { list-style:decimal }
li + li { margin-top:.25em }
code, pre { font-family:ui-monospace, Consolas, monospace; background:var(--fb-panel); border-radius:5px }
code { padding:.1em .3em; font-size:.94em }
pre { overflow:auto; white-space:pre; padding:10px 12px; border:1px solid var(--fb-border); line-height:1.6; tab-size:4 }
pre code { padding:0 }
</style>
