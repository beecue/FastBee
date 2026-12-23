# FastBee 开源 Vue3 入口

开源 3.0.0 前端候选已完成 P3 已下达范围的离线核验。现有 `../vue` 仍为原入口。受限功能、真实业务验证及发布另审。不要将历史构建对照目录当作发布依赖。

使用Node22.14.0、npm10.8.2；依赖由唯一的 package-lock.json 锁定。项目内 .tools 可容纳校验过的便携工具，但不纳入源码。安装及本轮验证命令：

    npm ci --ignore-scripts --engine-strict --registry=https://registry.npmjs.org/ --no-audit --no-fund
    npm run check:types
    npm run build
    npm run test:security
    npm run check:i18n

check:types 覆盖全部 src、脚本、测试和Vite配置；build 输出 dist。安全测试使用真实生产请求、Pinia、内存Router及受控Axios适配器，SSR及Vue内存渲染器编译实际SFC，覆盖真实分页参数/事件、动态缓存状态/生命周期和受控地图事件；不启动HTTP/Vite或业务服务。日志及SSR产物放 .checks，不提交。

从 .env.example 按需要建立本地配置。VITE_APP_BASE_API 默认 /prod-api；地图使用 VITE_APP_BAIDU_AK 公开浏览器公钥，不内置真实凭据。地图和微信SDK只在认证通过后的相应页面/交互加载；本轮未调用这些外部服务。

发布时记录构建变量标识与产物摘要，保留 `VITE_APP_BASE_API` 和 `VITE_APP_MQTT_SERVER_URL` 的原有覆盖语义。主站和 H5 分别核对静态资源与刷新回退。

会话沿用 Admin-Token Cookie、Bearer请求头和旧API路径。先通过 getInfo 恢复权威角色/权限/改密标志，再加载菜单和布局。默认改密路由独立于业务布局，改后退出并重新登录；普通403或临时网络失败保留有效登录态。未迁移视图不注册为空白业务页。

登录保留旧账号/验证码/记住密码和微信回调绑定入口；不新增商业OAuth/license/租户/AI入口。记住密码使用浏览器WebCrypto，本地无法安全使用时提示并继续本次登录。R06移除R05新增的找回密码页面、路由及可见链接；旧未消费短信/找回API仅保留原路径、方法和载荷透传，后端契约缺口仍待后续核定，不声明真实可用。

本轮没有验证浏览器像素/焦点/触控、真实后端登录与数据、地图/微信及部署。设计参照商业DESIGN的语义变量与布局约定，实际保留开源API/权限和业务能力。执行及审查入口：[共享文档](../ai-context/shared-conversation-document/架构升级3.0.0加引入AI.md)第25/26节。
