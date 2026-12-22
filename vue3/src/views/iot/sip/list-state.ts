import { ref, watch } from 'vue';
import { useIotPage } from '../../../core/iot';
import type { Services } from '../../../core/services';
import { entities, type AdminReply, type Entity } from '../../../types/admin';

/** 通道和媒体列表单独管理等待与错误，刷新时保留同一上下文上次成功的内容。 */
export function useSipList(s: Services, request: () => Promise<AdminReply>) {
  const scope = useIotPage(s, 'iot:video:list');
  const rows = ref<Entity[]>([]), total = ref(0), loaded = ref(false);
  let version = 0;

  function clear() {
    version++;
    scope.invalidate();
    rows.value = [];
    total.value = 0;
    loaded.value = false;
    scope.state.error = '';
  }

  async function load() {
    if (!scope.state.active || !scope.allowed()) return;
    const ticket = ++version;
    scope.invalidate();
    loaded.value = false;
    const result = await scope.read('list', request);
    if (!result || ticket !== version || !scope.allowed()) return;
    rows.value = entities(result.rows);
    total.value = result.total ?? rows.value.length;
    loaded.value = true;
  }

  watch(() => scope.state.active, active => { if (!active) clear(); }, { flush: 'sync' });
  scope.onStart(() => void load());
  return { rows, total, loaded, state: scope.state, load, clear };
}
