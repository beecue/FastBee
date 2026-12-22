import type { User } from '../types';
import { entity, type AdminReply, type Entity } from '../types/admin';

type Viewer = User & { roles?: { dataScope?: string }[] };
type DeviceAccess =
  | { kind: 'owner' | 'visible' }
  | { kind: 'shared'; permissions: string[] };

export function isDeviceOwner(device: Entity) {
  return device.isOwner === 1 || device.isOwner === '1';
}

export function isSharedDevice(device: Entity) {
  return device.isOwner === 0 || device.isOwner === '0';
}

export function positiveId(value: unknown): string | undefined {
  if (typeof value === 'number' && Number.isSafeInteger(value) && value > 0) return String(value);
  if (typeof value === 'string' && /^[1-9]\d*$/.test(value)) return value;
}

function sameId(value: unknown, expected: unknown) {
  return positiveId(value) === String(expected);
}

/** 与详情接口的数据范围一致。个人关系不存在时仅确认可见性，不能据此授予分享或物模型操作权。 */
function visibleWithoutRelation(device: Entity, user: Viewer) {
  return sameId(device.userId, user.userId) || sameId(device.tenantId, user.userId)
    || sameId(user.userId, 1) || (Array.isArray(user.roles) && user.roles.some(role => role?.dataScope === '1'));
}

/** 详情可能不含 isOwner。只有成功的双 ID 查询才能补充当前用户的关系。 */
export async function resolveDeviceAccess(
  device: Entity, user: Viewer, read: () => Promise<AdminReply | undefined>
): Promise<DeviceAccess | undefined> {
  if (!positiveId(user.userId)) return;
  const matchesOwner = device.userId == null || sameId(device.userId, user.userId);
  if (isDeviceOwner(device)) return matchesOwner ? {kind: 'owner'} : undefined;
  const shared = isSharedDevice(device);
  if (!shared && device.isOwner != null) return;

  const result = await read();
  if (result?.code !== 200) return;
  // AjaxResult.success(null) 省略 data。空对象、显式 null 或读取失败不能作为无个人关系的证据。
  if (!('data' in result)) {
    if (!shared && visibleWithoutRelation(device, user)) return {kind: 'visible'};
    return;
  }
  const row = entity(result.data);
  if (row.delFlag === '2' || row.delFlag === 2) return;
  if (row.perms != null && typeof row.perms !== 'string') return;
  // 兼容旧分享回执只含 perms 的形式。详情必须已明确为分享，且回执携带的标识不能冲突。
  const partial = shared && !('isOwner' in row) && typeof row.perms === 'string';
  if ((!partial || 'deviceId' in row) && !sameId(row.deviceId, device.deviceId)) return;
  if ((!partial || 'userId' in row) && !sameId(row.userId, user.userId)) return;
  if (isDeviceOwner(row)) return !shared && matchesOwner ? {kind: 'owner'} : undefined;
  if (!partial && !isSharedDevice(row)) return;
  if (row.perms === null) return {kind: 'shared', permissions: []};
  if (typeof row.perms === 'string') {
    return {kind: 'shared', permissions: row.perms.split(',').filter(Boolean)};
  }
}
