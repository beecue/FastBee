import assert from 'node:assert/strict';
import { test } from 'node:test';
import { defineComponent, h, ref } from 'vue';
import { controlledGlobals, settle } from './memory-renderer';
import { all, click, fixture } from './r09-fixture';
import { component, deferred } from './r13-fixture';

async function voice() {
  const Input = await component('views/ai/chat/VoiceInput.vue');
  const f = fixture(), disabled = ref(false), text: string[] = [], states: boolean[] = [];
  const m = await f.mount(defineComponent({
    setup: () => () => h(Input, {
      disabled: disabled.value,
      onText: (value: string) => text.push(value),
      onListening: (active: boolean) => states.push(active),
    }),
  }));
  const restore = controlledGlobals();
  const instances: MockRecognition[] = [];
  class MockRecognition {
    lang = '';
    stopped = false;
    aborted = false;
    onresult!: (event: object) => void;
    onerror!: (event: {error: string}) => void;
    onend!: () => void;
    start() { instances.push(this); }
    stop() { this.stopped = true; }
    abort() { this.aborted = true; }
    transcript(value: string, isFinal = true) {
      this.onresult({ resultIndex: 0, results: [{ isFinal, 0: { transcript: value } }] });
    }
  }
  m.mount();
  const button = () => all(m.container).find(n => n.props.class === 'voice-button')!;
  return {
    f, text, states, instances, disabled, button,
    install(prefixed = false) {
      Object.assign(window, { [prefixed ? 'webkitSpeechRecognition' : 'SpeechRecognition']: MockRecognition });
    },
    dispose() { m.unmount(); restore(); },
  };
}

test('没有浏览器支持或用户不同意时不启用录音，允许后只将最终文字传给草稿', async () => {
  const v = await voice();
  try {
    await click(v.button());
    assert.deepEqual(v.f.warnings, [v.f.s.t('copilot.voiceUnavailable')]);
    v.install(true);
    v.f.s.confirm = async () => false;
    await click(v.button());
    assert.equal(v.instances.length, 0);
    const prompts: string[] = [];
    v.f.s.confirm = async message => { prompts.push(message); return true; };
    v.f.s.preferences.language = 'en-US';
    await click(v.button());
    const input = v.instances[0];
    assert.equal(input.lang, 'en-US');
    assert.equal(v.button().props['aria-pressed'], true);
    input.transcript('partial', false);
    assert.deepEqual(v.text, []);
    await click(v.button());
    assert.equal(input.stopped, true);
    input.transcript(' hello ');
    input.onend();
    input.transcript('late');
    assert.deepEqual(v.text, ['hello']);
    assert.deepEqual(v.states, [true, false]);
    await click(v.button());
    assert.deepEqual(prompts, [v.f.s.t('copilot.voiceConfirm')]);
    assert.equal(v.f.calls.length, 0);
  } finally { v.dispose(); }
});

test('停用时废弃迟到的确认和识别结果，卸载后静默清理麦克风', async () => {
  const v = await voice();
  v.install();
  const decision = deferred<boolean>();
  v.f.s.confirm = () => decision.promise;
  try {
    const pending = click(v.button());
    v.disabled.value = true;
    await settle();
    decision.resolve(true);
    await pending;
    assert.equal(v.instances.length, 0);
    v.disabled.value = false;
    await settle();
    await click(v.button());
    v.disabled.value = true;
    await settle();
    assert.equal(v.instances[0].aborted, true);
    v.disabled.value = false;
    await settle();
    await click(v.button());
    v.instances[0].transcript('上次问题');
    v.instances[0].onerror({error: 'aborted'});
    v.instances[0].onend();
    assert.equal(v.button().props['aria-pressed'], true);
  } finally { v.dispose(); }
  assert.equal(v.instances[1].aborted, true);
  v.instances[1].transcript('迟到结果');
  assert.deepEqual(v.text, []);
  assert.deepEqual(v.f.warnings, []);
  assert.deepEqual(v.states, [true, false, true, false]);
});

test('拒绝权限、缺少麦克风和服务异常均还原按钮并给出本地化提示', async () => {
  const v = await voice();
  try {
    v.install();
    for (const [error, key] of [['not-allowed', 'voiceDenied'], ['audio-capture', 'voiceUnavailable'], ['network', 'voiceError']]) {
      await click(v.button());
      const input = v.instances.at(-1)!;
      input.onerror({ error });
      input.onend();
      await settle();
      assert.equal(v.f.warnings.at(-1), v.f.s.t('copilot.' + key));
      assert.equal(v.button().props['aria-pressed'], false);
    }
    assert.deepEqual(v.states, [true, false, true, false, true, false]);
  } finally { v.dispose(); }
});
