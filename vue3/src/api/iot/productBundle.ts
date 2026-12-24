import { isRecord, type Id } from '../../types';
import type { HttpClient } from '../../utils/request';

export type TemplateKind = 'full' | 'product' | 'model' | 'device';
export interface BundleResult {
  dryRun: boolean;
  valid: boolean;
  productId: Id | null;
  productCount: number;
  thingsModelCount: number;
  deviceCount: number;
  requiresPublish: boolean;
  errors: Array<{ path: string; code: string; message: string }>;
}

const url = '/iot/product/importBundle';

export function createProductBundleApi(http: HttpClient) {
  async function template(kind: TemplateKind) {
    const data = await http.request<unknown>({ url: url + '/template', method: 'get', params: { kind }, silent: true });
    if (!isRecord(data) || !isRecord(data._instructions)) return null;
    return new Blob([JSON.stringify(data, null, 2)], { type: 'application/json;charset=utf-8' });
  }

  async function submit(file: File, dryRun: boolean, targetProductId?: Id) {
    // 原文件直接上传，保留重复键等需由服务端检测的原始信息。
    const data = new FormData();
    data.append('file', file);
    data.append('dryRun', String(dryRun));
    if (targetProductId != null) data.append('targetProductId', String(targetProductId));
    const reply = await http.request<{ code: number; data?: BundleResult }>({
      url, method: 'post', data, timeout: 60000, silent: true,
    });
    const result = reply?.data;
    if (reply?.code !== 200 || !result || result.dryRun !== dryRun || typeof result.valid !== 'boolean'
        || !Array.isArray(result.errors) || (result.valid && result.errors.length > 0)
        || (result.valid && !dryRun && !result.productId)) return null;
    return result;
  }
  return { template, submit };
}
