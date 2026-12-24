const scripts = new Map<string, Promise<void>>();
/** 只由真实页面交互调用；加载失败允许独立重试，不在认证入口预加载。 */
export function loadScript(url: string, id: string): Promise<void> {
  const old = scripts.get(id); if (old) return old;
  const promise = new Promise<void>((resolve, reject) => {
    const script = document.createElement('script'); script.id = id; script.src = url; script.async = true;
    const timer = setTimeout(() => { script.remove(); scripts.delete(id); reject(new Error('SDK timeout')); }, 15000);
    script.onload = () => { clearTimeout(timer); resolve(); };
    script.onerror = () => { clearTimeout(timer); script.remove(); scripts.delete(id); reject(new Error('SDK unavailable')); };
    document.head.appendChild(script);
  });
  scripts.set(id, promise); return promise;
}
export interface MapPoint { lng: number; lat: number; }
export interface MapLabel { setStyle(style: Record<string, string>): void; }
export interface MapMarker { setTitle(title: string): void; setLabel(label: MapLabel): void; addEventListener(event: string, handler: () => void): void; removeEventListener(event: string, handler: () => void): void; }
export interface BaiduMap { checkResize?(): void; centerAndZoom(point: MapPoint, zoom: number): void; enableScrollWheelZoom(): void; disableScrollWheelZoom(): void; addOverlay(marker: MapMarker): void; clearOverlays(): void; }
export interface BaiduNamespace { Map: new (element: HTMLElement) => BaiduMap; Point: new (lng: number, lat: number) => MapPoint; Marker: new (point: MapPoint, options?: object) => MapMarker; Label: new (text: string, options?: object) => MapLabel; }
export interface WxOptions { id: string; appid: string; scope: string; redirect_uri: string; state: string; style: string; }
declare global { interface Window { BMap?: BaiduNamespace; WxLogin?: new (options: WxOptions) => object; fastbeeMapReady?: () => void; } }
let mapFlight: Promise<BaiduNamespace> | undefined;
export function loadMap(key: string): Promise<BaiduNamespace> {
  if (window.BMap) return Promise.resolve(window.BMap);
  if (mapFlight) return mapFlight;
  let callback: (() => void) | undefined, timer: ReturnType<typeof setTimeout> | undefined;
  mapFlight = new Promise<BaiduNamespace>((resolve,reject) => {
    callback = () => { if (window.BMap) resolve(window.BMap); else reject(new Error('Map unavailable')); };
    window.fastbeeMapReady = callback;
    timer = setTimeout(() => reject(new Error('Map callback timeout')),15000);
    void loadScript('https://api.map.baidu.com/api?v=3.0&ak=' + encodeURIComponent(key) + '&callback=fastbeeMapReady','fastbee-baidu-map').then(() => { if (window.BMap) callback?.(); },reject);
  }).catch(error => { scripts.delete('fastbee-baidu-map'); document.getElementById('fastbee-baidu-map')?.remove(); throw error; }).finally(() => {
    if (timer) clearTimeout(timer);
    if (window.fastbeeMapReady === callback) delete window.fastbeeMapReady;
    mapFlight = undefined;
  });
  return mapFlight;
}
