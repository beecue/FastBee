import type { MenuEntry, Translator } from '../types';

// 只对标题做有限的近似匹配，路径按原文匹配。每行保留上一步编辑距离。
function near(title: string, term: string) {
  if (term.length < 4 || term.length > 64) return false;
  const limit = Math.min(2, Math.floor(term.length / 4));
  const row = Array.from({ length: term.length + 1 }, (_, i) => i);
  for (const char of title.slice(0, 256)) {
    let diagonal = 0;
    for (let i = 1; i <= term.length; i++) {
      const before = row[i]!;
      row[i] = Math.min(before + 1, row[i - 1]! + 1, diagonal + Number(char !== term[i - 1]));
      diagonal = before;
    }
    if (row[term.length]! <= limit) return true;
  }
  return false;
}

export function searchMenu(visible: MenuEntry[], query: string, t: Translator) {
  const term = query.trim().toLowerCase();
  const results: { path: string; external?: string; label: string; score: number }[] = [];
  function visit(items: MenuEntry[], parents: string[]) {
    for (const item of items) {
      const title = item.titleKey ? t(item.titleKey) : item.title || item.path;
      const parts = [...parents, title];
      if (item.children?.length) {
        visit(item.children, parts);
        continue;
      }
      const label = parts.join(' / ');
      const path = item.path.split(/[?#]/, 1)[0]!.toLowerCase();
      const name = title.toLowerCase();
      const score = !term || name === term || path === term ? 0 :
        name.includes(term) ? 1 : label.toLowerCase().includes(term) ? 2 :
        path.includes(term) ? 3 : near(name, term) ? 4 : -1;
      if (score >= 0) results.push({ path: item.path, external: item.external, label, score });
    }
  }
  visit(visible, []);
  return results.sort((a, b) => a.score - b.score);
}
