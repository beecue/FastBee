import { reactive } from 'vue';
import type { Resource, LoadStatus } from '../types';
import { errorText } from '../types';
import { ApiError } from '../utils/security';
export function resource<T>() { return reactive({ status: 'idle' as LoadStatus, data: null as T | null, error: '' }) as Resource<T>; }
export async function loadResource<T>(target: Resource<T>, fetch: () => Promise<T>, allowed = true, empty: (value: T) => boolean = () => false, current: () => boolean = () => true) {
  if (!allowed) { target.status = 'forbidden'; target.data = null; return; }
  target.status = 'loading'; target.error = '';
  try { const data = await fetch(); if (current()) { target.data = data; target.status = empty(data) ? 'empty' : 'success'; } }
  catch (error) { if (current()) { target.data = null; target.status = error instanceof ApiError && error.kind === 'forbidden' ? 'forbidden' : 'error'; target.error = errorText(error); } }
}
