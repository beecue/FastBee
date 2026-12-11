import type { RouteComponent,RouteRecordRaw } from 'vue-router';
import type { ViewRegistry } from './dynamic';
/** 原隐藏路由保留参数、权限和返回路径；没有真实视图时不注册占位页。 */
export function createAdminRoutes(layout:RouteComponent,views:ViewRegistry):RouteRecordRaw[]{
  const definitions=[
    {path:'/system/user-auth',child:'role/:userId(\\d+)',view:'system/user/authRole',name:'AuthRole',permission:'system:user:edit',titleKey:'admin.assignRoles',activeMenu:'/system/user'},
    {path:'/system/role-auth',child:'user/:roleId(\\d+)',view:'system/role/authUser',name:'AuthUser',permission:'system:role:edit',titleKey:'admin.assignUsers',activeMenu:'/system/role'},
    {path:'/system/dict-data',child:'index/:dictId(\\d+)',view:'system/dict/data',name:'Data',permission:'system:dict:list',titleKey:'admin.dictData',activeMenu:'/system/dict'},
    {path:'/monitor/job-log',child:'index/:jobId(\\d+)',view:'monitor/job/log',name:'JobLog',permission:'monitor:job:list',titleKey:'admin.jobLog',activeMenu:'/monitor/job'},
    {path:'/tool/gen-edit',child:'index/:tableId(\\d+)',view:'tool/gen/editTable',name:'GenEdit',permission:'tool:gen:edit',titleKey:'admin.genEdit',activeMenu:'/tool/gen'},
  ];
  return definitions.filter(definition=>views[definition.view]).map(definition=>({path:definition.path,component:layout,meta:{business:true,permissions:[definition.permission]},children:[{path:definition.child,name:definition.name,component:views[definition.view] as RouteComponent,meta:{business:true,permissions:[definition.permission],titleKey:definition.titleKey,activeMenu:definition.activeMenu}}]}));
}
