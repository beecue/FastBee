import assert from 'node:assert/strict';
import { test } from 'node:test';
import { all, fixture, label } from './r09-fixture';

async function render(text: string) {
  const f = fixture();
  const view = await f.mount('views/ai/chat/AssistantText.vue', { text });
  view.mount();
  try {
    assert.equal(f.calls.length, 0);
    return all(view.container);
  } finally {
    view.unmount();
  }
}

test('助手回复按段落、标题、列表和行内标记展示中英文', async () => {
  const nodes = await render([
    '### MQTT 接入', '先检查**设备状态**。', 'Check `clientId`.',
    '', '排查步骤', '- **连接**', '- 检查网络', '3. 核对端口', '4. 重试',
  ].join('\r\n'));
  const ofType = (type: string) => nodes.filter(n => n.type === type);
  assert.equal(ofType('h4').length, 1);
  assert.equal(ofType('p').length, 2);
  assert.deepEqual(ofType('strong').map(label), ['设备状态', '连接']);
  assert.deepEqual(ofType('code').map(label), ['clientId']);
  assert.equal(ofType('ul').length, 1);
  assert.equal(ofType('ol')[0].props.start, 3);
  assert.equal(ofType('li').length, 4);
});

test('HTML、链接与代码块只作文本，保留缩进和未闭合代码', async () => {
  const raw = '<img src="/x" onerror="alert(1)"> [链接](https://example.invalid) <script>alert(2)</script>';
  const code = '  **原文**\n- `value`\n' + raw;
  const nodes = await render([raw, '```txt', code, '```', '```', '  unfinished'].join('\n'));
  assert.ok(nodes.some(n => n.text === raw));
  assert.deepEqual(nodes.filter(n => n.type === 'code').map(label), [code, '  unfinished']);
  assert.equal(nodes.filter(n => n.type === 'pre').length, 2);
  assert.ok(nodes.every(n => !['img', 'a', 'script', 'strong', 'li'].includes(n.type)));
  assert.ok(nodes.every(n => !('innerHTML' in n.props) && !('href' in n.props) && !('src' in n.props)));
});

test('过长或标记密集的回答保留完整文本并限制节点数量', async () => {
  for (const text of ['字'.repeat(65537), '- 项目\n'.repeat(513), '**ab**'.repeat(2000)]) {
    const nodes = await render(text);
    assert.ok(nodes.length < 10);
    assert.ok(nodes.some(n => n.text === text));
  }
});
