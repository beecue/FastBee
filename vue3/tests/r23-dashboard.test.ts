import { test } from 'node:test';
import assert from 'node:assert/strict';
import { resolve } from 'node:path';
import { runInNewContext } from 'node:vm';
import { build } from 'vite';
import vue from '@vitejs/plugin-vue';
import { init, use } from 'echarts/core';
import { RadarChart } from 'echarts/charts';
import { LegendComponent, RadarComponent, TooltipComponent } from 'echarts/components';
import { SVGRenderer } from 'echarts/renderers';
import * as Vue from 'vue';
import { mountMemory, textOf } from './memory-renderer';
import { all, click, settle } from './r13-fixture';
import { harness } from './harness';
import type { Locale } from '../src/types';
import { labels, metrics } from '../src/examples/legacy-dashboard/dashboard';

type Option = {
  color: string[];
  series: Array<{ type: string; name: string; stack?: string; roseType?: string; data: Array<number | { value: number | number[] }> }>;
  tooltip: { trigger: string; formatter?: string; valueFormatter?: (n: number) => string };
  radar?: { indicator: { max: number }[] };
};
type Chart = { options: Option[]; disposed: boolean; resizes: number };

// 编译组合和真实图表容器，只有绘图引擎、宿主节点和浏览器时钟受控。
async function assemble() {
  const globals = { vue: 'Vue', 'echarts/core': 'engine', 'echarts/charts': 'charts',
    'echarts/components': 'components', 'echarts/renderers': 'renderers' };
  const result = await build({
    configFile: false, plugins: [vue()], logLevel: 'error',
    build: { write: false, minify: false, lib: { entry: resolve(import.meta.dirname, '../src/examples/legacy-dashboard/IndexV1.vue'),
      name: 'Dashboard', formats: ['iife'] }, rollupOptions: { external: Object.keys(globals), output: { globals } } },
  });
  const bundle = Array.isArray(result) ? result[0] : result;
  assert.ok('output' in bundle);
  const chunk = bundle.output.find(entry => entry.type === 'chunk');
  assert.ok(chunk?.type === 'chunk');
  const charts: Chart[] = [], observers = new Set<() => void>(), frames = new Map<number, FrameRequestCallback>();
  let serial = 0;
  const engine = {
    use() {},
    init() {
      const chart = { options: [] as Option[], disposed: false, resizes: 0,
        setOption(option: Option) { assert.equal(this.disposed, false); this.options.push(option); },
        resize() { this.resizes++; }, dispose() { assert.equal(this.disposed, false); this.disposed = true; } };
      charts.push(chart);
      return chart;
    },
  };
  const view = runInNewContext(chunk.code + '\nDashboard', {
    Vue, engine, charts: {}, components: {}, renderers: {}, window: {},
    requestAnimationFrame(fn: FrameRequestCallback) { frames.set(++serial, fn); return serial; },
    cancelAnimationFrame(id: number) { frames.delete(id); },
    ResizeObserver: class {
      constructor(private fn: () => void) {}
      observe() { observers.add(this.fn); }
      disconnect() { observers.delete(this.fn); }
    },
  }) as Vue.Component;
  const visible = Vue.ref(true), props = Vue.reactive({ language: 'zh-CN' as Locale, dark: false });
  const app = mountMemory(Vue.defineComponent(() => () => Vue.h(Vue.KeepAlive, null, {
    default: () => visible.value ? Vue.h(view, { ...props }) : null,
  })), harness().s);
  app.mount();
  await settle();
  return { ...app, props, charts, visible, observers, frames,
    buttons: () => all(app.container).filter(node => node.type === 'button'),
    option: (n: number) => charts.filter(c => !c.disposed)[n].options.at(-1)!,
    async tick(at: number) {
      assert.equal(frames.size, 1);
      const [id, run] = [...frames][0];
      frames.delete(id); run(at); await settle();
    },
  };
}

test('R23 四卡按各自时长计数，连续切换通过真实事件更新两组七日数据', async () => {
  const demo = await assemble();
  try {
    const numbers = () => all(demo.container).filter(node => node.type === 'strong').map(textOf);
    assert.deepEqual(numbers(), ['0', '0', '0', '0']);
    await demo.tick(100);
    for (const [index, time] of [2600, 3000, 3200, 3600].entries()) {
      await demo.tick(100 + time);
      const totals = ['102,400', '81,212', '9,280', '13,600'];
      assert.deepEqual(numbers().slice(0, index + 1), totals.slice(0, index + 1));
      if (index < 3) assert.notEqual(numbers()[index + 1], totals[index + 1]);
    }
    assert.equal(demo.frames.size, 0);
    for (const [step, index] of [0, 1, 2, 3, 2, 0, 0, 3].entries()) {
      if (step) await click(demo.buttons()[index]);
      assert.equal(demo.buttons()[index].props['aria-pressed'], true);
      const option = demo.option(0);
      assert.deepEqual(Array.from(option.series, s => Array.from(s.data)), [metrics[index].expected, metrics[index].actual]);
      assert.deepEqual(Array.from(option.series, s => s.name), ['预期', '实际']);
      assert.equal(option.tooltip.valueFormatter?.(20), '20 ' + labels['zh-CN'][metrics[index].key][1]);
      assert.equal(demo.charts.length, 4);
    }
  } finally { demo.unmount(); }
});

test('R23 雷达、玫瑰饼与堆叠柱保留样本，双语和主题更新全部面板', async () => {
  const demo = await assemble();
  try {
    assert.match(demo.text(), /静态样本/);
    const original = demo.charts.map(chart => chart.options[0].color[0]);
    demo.props.language = 'en-US'; demo.props.dark = true;
    await settle();
    assert.match(demo.text(), /Static sample · No live updates/);
    assert.match(demo.text(), /Department budgets and spending/);
    const values = (n: number) => Array.from(demo.option(n).series[0].data, d => typeof d === 'number' ? d : d.value);
    const radar = demo.option(1), pie = demo.option(2), bar = demo.option(3);
    assert.deepEqual(Array.from(radar.radar!.indicator, i => i.max), [10000, 20000, 20000, 20000, 20000, 20000]);
    assert.equal(JSON.stringify(values(1)), '[[5000,7000,12000,11000,15000,14000],[4000,9000,15000,15000,13000,11000],[5500,11000,12000,15000,12000,12000]]');
    assert.equal(radar.tooltip.trigger, 'item');
    assert.equal(radar.tooltip.valueFormatter?.(2500), '2,500 monetary units');
    assert.equal(pie.series[0].roseType, 'radius');
    assert.deepEqual(values(2), [320, 240, 149, 100, 59]);
    assert.match(pie.tooltip.formatter!, /articles.*\{d\}%/);
    assert.deepEqual(Array.from(bar.series, s => s.stack), ['vistors', 'vistors', 'vistors']);
    assert.deepEqual(Array.from(bar.series, s => Array.from(s.data)), [79, 80, 30].map(x => [x, 52, 200, 334, 390, 330, 220]));
    assert.equal(bar.tooltip.valueFormatter?.(30), '30 people');
    original.forEach((color, i) => assert.notEqual(demo.option(i).color[0], color));
    demo.props.language = 'zh-CN'; demo.props.dark = false;
    await settle();
    assert.doesNotMatch(demo.text(), /Static sample/);
    original.forEach((color, i) => assert.equal(demo.option(i).color[0], color));
  } finally { demo.unmount(); }
});

test('R23 重复激活无重复观察器，停用和卸载释放动画与图表，过期回调无效', async () => {
  const demo = await assemble();
  try {
    await demo.tick(0); await demo.tick(450);
    const counts = demo.buttons().map(textOf);
    for (let i = 0; i < 3; i++) {
      assert.equal(demo.observers.size, 4);
      assert.equal(demo.frames.size, 1);
      const callbacks = [...demo.observers], current = demo.charts.slice(-4);
      callbacks.forEach(fn => fn());
      assert.ok(current.every(chart => chart.resizes === 1));
      demo.visible.value = false;
      await settle();
      assert.equal(demo.observers.size + demo.frames.size, 0);
      assert.ok(current.every(chart => chart.disposed));
      demo.visible.value = true;
      await settle();
      callbacks.forEach(fn => fn());
      assert.ok(current.every(chart => chart.resizes === 1));
      assert.ok(demo.charts.slice(-4).every(chart => chart.resizes === 0));
      assert.deepEqual(demo.buttons().map(textOf), counts);
    }
  } finally { demo.unmount(); }
  assert.equal(demo.observers.size + demo.frames.size, 0);
  assert.ok(demo.charts.every(chart => chart.disposed));
});

test('R24 同一雷达实例往返跨越 355px，半径和字号恢复且图例选择保持', async () => {
  use([RadarChart, RadarComponent, LegendComponent, TooltipComponent, SVGRenderer]);
  const demo = await assemble();
  try {
    // 从实际组件拿到完整配置，交由同版本 ECharts 计算媒体规则，宽度变化只调用 resize。
    const option = demo.charts.find(c => c.options[0].series[0].type === 'radar')!.options[0];
    const hidden = labels['zh-CN'].spending[2];
    for (const widths of [[401, 306, 401, 355, 356, 355, 401], [306, 401, 306, 356, 355, 356, 306]]) {
      const chart = init(null, undefined, { renderer: 'svg', ssr: true, width: widths[0], height: 300 });
      try {
        chart.setOption({ ...option, animation: false });
        chart.dispatchAction({ type: 'legendUnSelect', name: hidden });
        for (const [index, width] of widths.entries()) {
          if (index) chart.resize({ width });
          const { radar, legend, textStyle } = chart.getOption() as {
            radar: { radius: string; axisName: { fontSize?: number } }[];
            legend: { selected: Record<string, boolean> }[];
            textStyle: { fontSize: number };
          };
          assert.equal(chart.getWidth(), width);
          assert.equal(legend[0].selected[hidden], false);
          assert.deepEqual([radar[0].radius, radar[0].axisName.fontSize ?? textStyle.fontSize],
            width <= 355 ? ['42%', 10] : ['57%', 12], widths.slice(0, index + 1).join(' → '));
        }
      } finally { chart.dispose(); }
    }
  } finally { demo.unmount(); }
});
