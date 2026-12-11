declare module 'vue-cropper/dist/vue-cropper.es.js' {
  import type { DefineComponent } from 'vue';
  /** vue-cropper1.1.4公开ES模块；仅声明本工程实际消费的属性与事件。 */
  export const VueCropper: DefineComponent<{
    img?: string; autoCrop?: boolean; fixed?: boolean; fixedNumber?: number[];
    autoCropWidth?: number; autoCropHeight?: number; outputType?: 'png' | 'jpeg' | 'webp';
    info?: boolean; onRealTime?: (value: { url: string }) => void;
  }>;
}
