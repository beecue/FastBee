import type { Locale } from '../../types';

export const metrics = [
  { key: 'newVisitis', total: 102400, duration: 2600,
    expected: [100, 120, 161, 134, 105, 160, 165], actual: [120, 82, 91, 154, 162, 140, 145] },
  { key: 'messages', total: 81212, duration: 3000,
    expected: [200, 192, 120, 144, 160, 130, 140], actual: [180, 160, 151, 106, 145, 150, 130] },
  { key: 'purchases', total: 9280, duration: 3200,
    expected: [80, 100, 121, 104, 105, 90, 100], actual: [120, 90, 100, 138, 142, 130, 130] },
  { key: 'shoppings', total: 13600, duration: 3600,
    expected: [130, 140, 141, 142, 145, 150, 160], actual: [120, 82, 91, 154, 162, 140, 130] },
] as const;
export type Metric = (typeof metrics)[number];
export type MetricKey = Metric['key'];
export interface ChartProps { language: Locale; dark: boolean }

// 示例的资源随组合加载，避免把旧演示文案带入业务首页。原数据未声明币种。
export const labels = {
  'zh-CN': {
    title: '仪表示例', note: '静态样本 · 无实时更新', week: '示例周', budgetPeriod: '示例预算期',
    newVisitis: ['访客', '人'], messages: ['消息', '条'], purchases: ['金额', '金额单位'], shoppings: ['订单', '单'],
    days: ['周一', '周二', '周三', '周四', '周五', '周六', '周日'], lines: ['预期', '实际'],
    budget: '部门预算与支出', spending: ['分配预算', '预期支出', '实际支出'],
    departments: ['销售', '行政', '信息技术', '客户支持', '研发', '市场营销'],
    articles: '每周文章', articleUnit: '篇', categories: ['行业', '技术', '外汇', '黄金', '预测'],
    visitors: '各页面访客', pages: ['页面 A', '页面 B', '页面 C'],
  },
  'en-US': {
    title: 'Dashboard example', note: 'Static sample · No live updates', week: 'Sample week', budgetPeriod: 'Sample budget period',
    newVisitis: ['Visitors', 'people'], messages: ['Messages', 'messages'], purchases: ['Amount', 'monetary units'], shoppings: ['Orders', 'orders'],
    days: ['Mon', 'Tue', 'Wed', 'Thu', 'Fri', 'Sat', 'Sun'], lines: ['Expected', 'Actual'],
    budget: 'Department budgets and spending', spending: ['Allocated Budget', 'Expected Spending', 'Actual Spending'],
    departments: ['Sales', 'Administration', 'Information Technology', 'Customer Support', 'Development', 'Marketing'],
    articles: 'Weekly articles', articleUnit: 'articles', categories: ['Industries', 'Technology', 'Forex', 'Gold', 'Forecasts'],
    visitors: 'Visitors by page', pages: ['pageA', 'pageB', 'pageC'],
  },
} as const;

export function chartStyle(dark: boolean) {
  const text = dark ? '#dbe5f4' : '#465973';
  const line = dark ? '#394a61' : '#dbe4ef';
  return {
    color: dark ? ['#86a7ff', '#55d3c0', '#f0b968', '#bb9dfb', '#fb94a6']
      : ['#486ff2', '#128979', '#ce8120', '#815acc', '#d25271'],
    textStyle: { color: text },
    legend: { bottom: 0, left: 'center', itemWidth: 16, itemHeight: 10, itemGap: 10, textStyle: { color: text } },
    tooltip: { confine: true, backgroundColor: dark ? '#1e293b' : '#ffffff', borderColor: line, textStyle: { color: text } },
  };
}

export function weeklyAxes({ dark, language }: ChartProps, unit: string, pointer: 'shadow' | 'cross') {
  const style = chartStyle(dark);
  const lineStyle = { color: style.tooltip.borderColor };
  return {
    ...style,
    grid: { left: 8, right: 14, top: 20, bottom: 42, containLabel: true },
    tooltip: { ...style.tooltip, trigger: 'axis', axisPointer: { type: pointer },
      valueFormatter: (value: number) => value.toLocaleString(language) + ' ' + unit },
    xAxis: { type: 'category', data: [...labels[language].days], boundaryGap: pointer === 'shadow',
      axisLine: { lineStyle }, axisLabel: style.textStyle, axisTick: { show: false } },
    yAxis: { type: 'value', axisLabel: style.textStyle, splitLine: { lineStyle } },
  };
}
