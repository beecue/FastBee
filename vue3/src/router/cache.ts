/** 每个实际路径对应独立的合法组件名，查询/hash沿用同一页面实例。 */
export function pageCacheName(path: string, revision = 0): string {
  return 'RouteView_' + Array.from(path, char => char.codePointAt(0)!.toString(16)).join('_') + (revision ? '_v' + revision : '');
}
