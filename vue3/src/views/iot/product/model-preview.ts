import { text, type Entity } from '../../../types/admin';

export const previewLimit = 100;

/** 旧版物模型 JSON 只包含业务字段，规格中的嵌套结构保持原样。 */
export function modelPreview(rows: Entity[]) {
  const properties: Entity[] = [], functions: Entity[] = [], events: Entity[] = [];
  let skipped = 0;
  for (const row of rows) {
    const type = row.type;
    const group = type === 1 || type === '1' ? properties
      : type === 2 || type === '2' ? functions
      : type === 3 || type === '3' ? events : undefined;
    if (!group) {
      skipped++;
      continue;
    }
    const datatype: unknown = JSON.parse(text(row.specs));
    if (!datatype || typeof datatype !== 'object' || Array.isArray(datatype)) {
      throw new Error('Invalid model specification');
    }
    const item = {
      id: row.identifier, name: row.modelName, isHistory: row.isHistory,
      isSharePerm: row.isSharePerm, isReadonly: row.isReadonly, datatype,
    };
    group.push(group === properties ? { ...item, isChart: row.isChart, isMonitor: row.isMonitor } : item);
  }
  return { json: JSON.stringify({ properties, functions, events }, null, 2), skipped };
}
