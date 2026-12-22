import { computed, ref, watch, type Ref } from 'vue';
import type { IotPage } from '../../core/iot';
import type { Services } from '../../core/services';
import type { Entity } from '../../types/admin';

type Phase = 'loading' | 'ready' | 'failed' | 'saved' | 'invalid' | 'denied' | 'missing';

function objectId(value: unknown): string | undefined {
  if (typeof value === 'number' && Number.isSafeInteger(value) && value > 0) return String(value);
  if (typeof value === 'string' && /^[1-9]\d*$/.test(value)) return value;
}

/** 只有原新增入口能创建对象。返回 ID 后，即使当前 URL 仍为 0，重读也只针对新对象。 */
export function useEditTarget(s: Services, page: IotPage, kind: 'product' | 'device',
  routeId: () => unknown, form: Ref<Entity>) {
  const key = kind + 'Id';
  const query = 'iot:' + kind + ':query';
  const phase = ref<Phase>('loading');
  const created = ref<string>();
  const target = computed(() => {
    const id = routeId();
    if (id === undefined || id === '0') return created.value ?? '';
    return objectId(id);
  });
  const editing = computed(() => !!target.value);
  const allowed = () => page.state.active && page.allowed('iot:device:add');
  const ready = computed(() => {
    if (phase.value !== 'ready' || !allowed()) return false;
    if (target.value === '') return form.value[key] === 0;
    return editing.value && page.allowed(query) && objectId(form.value[key]) === target.value;
  });
  const permission = computed(() => 'iot:' + kind + (editing.value ? ':edit' : ':add'));
  const canSave = computed(() => ready.value && page.allowed(permission.value));
  const retryable = computed(() => phase.value === 'failed' || phase.value === 'saved');
  const loadError = computed(() => {
    switch (phase.value) {
      case 'failed': return s.t('iot.editLoadFailed');
      case 'saved': return s.t('iot.editRefreshFailed');
      case 'denied': return s.t('request.forbidden');
      case 'invalid': return s.t('iot.invalidContext');
      case 'missing': return s.t('iot.editMissingId');
      default: return '';
    }
  });

  watch(routeId, () => {
    created.value = undefined;
    phase.value = 'loading';
  }, { flush: 'sync' });

  function begin() {
    page.invalidate();
    page.state.error = '';
    if (phase.value === 'missing') return;
    if (target.value === undefined) phase.value = 'invalid';
    else if (!allowed() || (editing.value && !page.allowed(query))) phase.value = 'denied';
    else {
      phase.value = 'loading';
      return target.value;
    }
  }

  function matches(row: Entity) {
    return editing.value && objectId(row[key]) === target.value;
  }

  function acceptCreated(row: Entity) {
    const id = objectId(row[key]);
    if (!id) {
      // 成功回执缺少标识时不能自动重试新增，需从列表核对结果。
      phase.value = 'missing';
      return false;
    }
    created.value = id;
    if (!page.allowed(query)) {
      phase.value = 'denied';
      return false;
    }
    return true;
  }

  return { phase, editing, ready, canSave, permission, retryable, loadError, begin, matches, acceptCreated };
}
