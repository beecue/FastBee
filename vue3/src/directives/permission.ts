import type { App, DirectiveBinding } from 'vue';
import type { Services } from '../core/services';
import { hasAnyPermission, hasAnyRole } from '../utils/security';
export function installPermissions(app: App, services: Services) {
  const create = (kind: 'permission' | 'role') => {
    const update = (element: HTMLElement, binding: DirectiveBinding<unknown>) => {
      const values = Array.isArray(binding.value) ? binding.value.filter((v): v is string => typeof v === 'string') : [];
      const allowed = values.length > 0 && (kind === 'permission' ? hasAnyPermission(services.user.permissions, values) : hasAnyRole(services.user.roles, values));
      element.hidden = !allowed; element.style.display = allowed ? '' : 'none';
    };
    return { mounted: update, updated: update };
  };
  app.directive('hasPermi', create('permission')); app.directive('hasRole', create('role'));
}
