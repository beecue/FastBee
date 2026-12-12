/** CodeMirror模式模块只注册语言，无导出；编辑器本体使用官方社区类型。 */
declare module 'codemirror/mode/javascript/javascript' {}
declare module 'codemirror/mode/groovy/groovy' {}
declare module 'codemirror/mode/sql/sql' {}

/** 使用官方发布的浏览器bundle，接口与同版本mqtt类型一致。 */
declare module 'mqtt/dist/mqtt.min.js' { import mqtt = require('mqtt'); export default mqtt; }
