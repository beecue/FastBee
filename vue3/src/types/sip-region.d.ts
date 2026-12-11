declare module 'element-china-area-data/dist/app.commonjs.js' {
 export interface RegionNode { value:string; label:string; children?:RegionNode[]; }
 export const regionData:RegionNode[];
 export const CodeToText:Record<string,string>;
 const areaData:{regionData:RegionNode[];CodeToText:Record<string,string>};
 export default areaData;
}
