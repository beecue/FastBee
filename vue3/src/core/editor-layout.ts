import { Connection, Document, Lock, OfficeBuilding, Operation, Picture, User } from '@element-plus/icons-vue';
import type { Component } from 'vue';
import type { ListDefinition } from './admin';
import type { Entity, Field } from '../types/admin';

export const editorEntities: Record<string, string> = {
  'admin.user': 'editorUi.entities.user',
  'admin.menu': 'editorUi.entities.menu',
  'admin.role': 'editorUi.entities.role',
  'admin.dept': 'editorUi.entities.dept',
  'admin.post': 'editorUi.entities.post',
  'admin.job': 'editorUi.entities.job',
  'admin.dict': 'editorUi.entities.dict',
  'admin.dictData': 'editorUi.entities.dictData',
  'admin.config': 'editorUi.entities.config',
  'admin.language': 'editorUi.entities.language',
  'admin.notice': 'editorUi.entities.notice',
  'iot.title.template': 'editorUi.entities.template',
  'iot.thingsModel': 'editorUi.entities.thingsModel',
  'iot.title.script': 'editorUi.entities.script',
  'iot.title.platform': 'editorUi.entities.platform',
  'iot.title.news': 'editorUi.entities.news',
  'iot.title.newsCategory': 'editorUi.entities.newsCategory',
  'iot.title.category': 'editorUi.entities.category',
  'iot.title.group': 'editorUi.entities.group',
  'iot.title.clientDetails': 'editorUi.entities.clientDetails',
};

interface Section {
  label: string;
  icon: Component;
  keys: string[];
}

// 只声明有独立业务含义的分区。未列出的普通字段沿用原始定义和顺序。
const sections: Record<string, Section[]> = {
  'admin.user': [
    { label: 'editorUi.account', icon: User, keys: ['userName', 'password', 'nickName', 'sex', 'phonenumber', 'email'] },
    { label: 'editorUi.organization', icon: OfficeBuilding, keys: ['deptId', 'postIds', 'roleIds', 'status', 'remark'] },
  ],
  'admin.menu': [
    { label: 'admin.basicInfo', icon: Document, keys: ['parentId', 'menuType', 'menuName', 'orderNum', 'icon'] },
    { label: 'editorUi.route', icon: Connection, keys: ['isFrame', 'path', 'component', 'query', 'isCache'] },
    { label: 'editorUi.access', icon: Lock, keys: ['perms', 'visible', 'status'] },
  ],
  'admin.job': [
    { label: 'admin.basicInfo', icon: Document, keys: ['jobName', 'jobGroup', 'invokeTarget'] },
    { label: 'editorUi.schedule', icon: Operation, keys: ['cronExpression', 'misfirePolicy', 'concurrent', 'status'] },
  ],
  'iot.title.platform': [
    { label: 'editorUi.application', icon: Lock, keys: ['platform', 'status', 'clientId', 'secretKey'] },
    { label: 'editorUi.redirects', icon: Connection, keys: ['redirectUri', 'bindUri', 'redirectLoginUri', 'errorMsgUri', 'remark'] },
  ],
  'iot.title.news': [
    { label: 'admin.basicInfo', icon: Document, keys: ['title', 'author', 'categoryId', 'status', 'isTop', 'isBanner', 'remark'] },
    { label: 'editorUi.article', icon: Picture, keys: ['imgUrl', 'content'] },
  ],
};

export function editorGroups(definition: ListDefinition, form: Entity) {
  const fields = (definition.fields ?? []).filter(field => !field.hidden?.(form));
  const layout = sections[definition.title];
  if (!layout) {
    const label = definition.title === 'admin.role' || definition.title === 'iot.title.script' ? 'admin.basicInfo' : '';
    return fields.length ? [{ label, icon: Document, fields }] : [];
  }
  const remaining = new Map(fields.map(field => [field.key, field]));
  const groups = layout.map(({ label, icon, keys }) => {
    const group: Field[] = [];
    for (const key of keys) {
      const field = remaining.get(key);
      if (field) group.push(field);
      remaining.delete(key);
    }
    return { label, icon, fields: group };
  });
  groups[0].fields.push(...remaining.values());
  return groups.filter(group => group.fields.length);
}

export function editorSize(definition: ListDefinition) {
  if (definition.title === 'iot.title.script') return 880;
  if (definition.fields?.some(field => field.kind === 'rich')) return 760;
  if (['admin.menu', 'admin.job', 'iot.title.template', 'iot.thingsModel'].includes(definition.title)) return 720;
  return (definition.fields?.length ?? 0) <= 5 ? 560 : 640;
}
