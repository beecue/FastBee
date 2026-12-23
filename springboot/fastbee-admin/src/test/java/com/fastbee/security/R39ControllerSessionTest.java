package com.fastbee.security;

import cn.dev33.satoken.context.SaTokenContextForThreadLocalStaff;
import cn.dev33.satoken.context.mock.SaStorageForMock;
import cn.dev33.satoken.context.model.SaRequest;
import cn.dev33.satoken.context.model.SaResponse;
import cn.dev33.satoken.stp.StpUtil;
import com.fastbee.common.constant.CacheConstants;
import com.fastbee.common.constant.Constants;
import com.fastbee.common.core.controller.BaseController;
import com.fastbee.common.core.domain.AjaxResult;
import com.fastbee.common.core.domain.entity.SysMenu;
import com.fastbee.common.core.domain.entity.SysRole;
import com.fastbee.common.core.domain.entity.SysUser;
import com.fastbee.common.core.domain.model.LoginUser;
import com.fastbee.common.core.redis.RedisCache;
import com.fastbee.common.exception.ServiceException;
import com.fastbee.common.utils.SecurityUtils;
import com.fastbee.data.controller.SceneController;
import com.fastbee.framework.config.I18nConfig;
import com.fastbee.framework.config.properties.PermitAllUrlProperties;
import com.fastbee.framework.interceptor.SessionPermissionInterceptor;
import com.fastbee.framework.security.filter.SessionAuthenticationFilter;
import com.fastbee.framework.web.exception.GlobalExceptionHandler;
import com.fastbee.framework.web.service.SysPermissionService;
import com.fastbee.framework.web.service.TokenService;
import com.fastbee.iot.domain.Scene;
import com.fastbee.iot.service.ISceneService;
import com.fastbee.iot.service.IUserSocialProfileService;
import com.fastbee.system.domain.SysConfig;
import com.fastbee.system.service.ISysConfigService;
import com.fastbee.system.service.ISysMenuService;
import com.fastbee.system.service.ISysRoleService;
import com.fastbee.system.service.ISysUserService;
import com.fastbee.web.controller.system.SysConfigController;
import com.fastbee.web.controller.system.SysMenuController;
import com.fastbee.web.controller.system.SysProfileController;
import com.fastbee.web.controller.system.SysRoleController;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.springframework.http.MediaType;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.util.ReflectionUtils;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.request.RequestContextHolder;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.Assert.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;

/** 平台实际签发与认证，业务服务及旧缓存隔离。只输出合成身份字段和调用结果。 */
public class R39ControllerSessionTest {
    private static final long ID = 39L, DEPT = 73L;
    private static final String NAME = "verified-owner";
    private static final String PROFILE = "/system/user/profile";
    private static final String MENU = "/system/menu/list";
    private static final Set<String> GRANTS = Set.of("system:menu:list", "system:config:add", "iot:scene:add", "system:role:edit");
    private final ObjectMapper json = new ObjectMapper();
    private final RedisCache legacy = mock(RedisCache.class);
    private final ISysUserService users = mock(ISysUserService.class);
    private final ISysMenuService menus = mock(ISysMenuService.class);
    private final IUserSocialProfileService social = mock(IUserSocialProfileService.class);
    private final ISceneService scenes = mock(ISceneService.class);
    private final ISysConfigService configs = mock(ISysConfigService.class);
    private final ISysRoleService roles = mock(ISysRoleService.class);
    private final TokenService tokens = new TokenService();
    private final Object[] dependencies = {legacy, users, menus, social, scenes, configs, roles};
    private TestMessages messages;
    private MockMvc mvc;
    private String first, second;
    private Set<String> grants = GRANTS;

    /** 仅在本测试的 MockMvc 中同时观测四个基类取值方法。 */
    @RestController
    public static class Identity extends BaseController {
        @GetMapping("/fixture/identity")
        public AjaxResult identity() {
            LoginUser login = getLoginUser();
            return success(Map.of("current", login == SecurityUtils.getLoginUser(), "id", getUserId(),
                    "dept", getDeptId(), "name", getUsername(), "language", login.getLanguage()));
        }
    }

    private static SysUser account(long id, String name, long dept) {
        SysUser user = new SysUser(id);
        user.setUserName(name);
        user.setNickName("initial");
        user.setDeptId(dept);
        user.setStatus("0");
        user.setDelFlag("0");
        return user;
    }

    private String issue(String language, boolean mustChange) {
        LoginUser login = new LoginUser(ID, 12L, language, account(ID, "at-issue", 12L), Set.of());
        login.setNeedChangePwd(mustChange);
        return tokens.createToken(login);
    }

    @Before public void setup() throws Exception {
        messages = new TestMessages();
        TestSaToken.start();
        RequestContextHolder.resetRequestAttributes();
        SysPermissionService permissions = new SysPermissionService();
        ReflectionTestUtils.setField(permissions, "menuService", menus);
        ReflectionTestUtils.setField(tokens, "permissionService", permissions);
        ReflectionTestUtils.setField(tokens, "userService", users);
        when(users.selectUserById(ID)).thenAnswer(i -> account(ID, NAME, DEPT));
        when(menus.selectMenuPermsByUserId(ID)).thenAnswer(i -> grants);
        when(users.selectUserRoleGroup(NAME)).thenReturn("role-39");
        when(users.selectUserPostGroup(NAME)).thenReturn("post-39");
        when(menus.selectMenuList(any(SysMenu.class), eq(ID))).thenReturn(List.of(new SysMenu()));
        when(configs.checkConfigKeyUnique(any())).thenReturn(true);
        when(configs.insertConfig(any())).thenReturn(1);
        when(scenes.insertScene(any())).thenReturn(1);
        when(roles.checkRoleNameUnique(any())).thenReturn(true);
        when(roles.checkRoleKeyUnique(any())).thenReturn(true);
        var menu = new SysMenuController();
        var profile = new SysProfileController();
        TestSaToken.useOrdinaryAccount(tokens, profile);
        var config = new SysConfigController();
        var role = new SysRoleController();
        var scene = new SceneController();
        var identity = new Identity();
        ReflectionTestUtils.setField(menu, "menuService", menus);
        ReflectionTestUtils.setField(profile, "userService", users);
        ReflectionTestUtils.setField(profile, "iUserSocialProfileService", social);
        ReflectionTestUtils.setField(profile, "tokenService", tokens);
        ReflectionTestUtils.setField(config, "configService", configs);
        ReflectionTestUtils.setField(role, "roleService", roles);
        ReflectionTestUtils.setField(role, "tokenService", tokens);
        ReflectionTestUtils.setField(role, "userService", users);
        ReflectionTestUtils.setField(role, "permissionService", permissions);
        ReflectionTestUtils.setField(scene, "sceneService", scenes);
        BaseController[] controllers = {menu, profile, config, role, scene, identity};
        // 同一夹具也能在修复前运行。仅旧版基类存在此字段，未命中时默认返回空。
        if (ReflectionUtils.findField(BaseController.class, "redisCache") != null) {
            for (var controller : controllers) ReflectionTestUtils.setField(controller, "redisCache", legacy);
        }
        mvc = MockMvcBuilders.standaloneSetup((Object[]) controllers)
                .addFilters(new SessionAuthenticationFilter(tokens, PermitAllUrlProperties::new))
                .addInterceptors(new SessionPermissionInterceptor())
                .setControllerAdvice(new GlobalExceptionHandler())
                .setLocaleResolver(new I18nConfig().localeResolver()).build();
        first = issue("en-US", false);
        second = issue("zh-CN", false);
        assertFalse(first.equals(second));
    }

    @After public void cleanup() throws Exception {
        TestSaToken.clear();
        RequestContextHolder.resetRequestAttributes();
        messages.close();
    }

    private static int calls(Object service, String method) {
        return (int) mockingDetails(service).getInvocations().stream()
                .filter(i -> method.equals(i.getMethod().getName())).count();
    }

    private static <T> T argument(Object mock, String method, int position) {
        return mockingDetails(mock).getInvocations().stream().filter(i -> method.equals(i.getMethod().getName()))
                .findFirst().orElseThrow().getArgument(position);
    }

    private MockHttpServletRequestBuilder scene() {
        return post("/iot/scene").contentType(MediaType.APPLICATION_JSON)
                .content("{\"sceneName\":\"light\",\"userId\":999,\"userName\":\"from-body\"}");
    }

    private MockHttpServletRequestBuilder config() {
        return post("/system/config").contentType(MediaType.APPLICATION_JSON)
                .content("{\"configName\":\"test\",\"configKey\":\"fixture.key\",\"configValue\":\"1\",\"createBy\":\"from-body\"}");
    }

    private MockHttpServletRequestBuilder role() {
        return put("/system/role").contentType(MediaType.APPLICATION_JSON)
                .content("{\"roleId\":47,\"roleName\":\"fixture\",\"roleKey\":\"fixture\",\"roleSort\":1,\"updateBy\":\"from-body\"}");
    }

    private MockHttpServletRequestBuilder profile() {
        return put(PROFILE).contentType(MediaType.APPLICATION_JSON)
                .content("{\"userId\":999,\"userName\":\"from-body\",\"nickName\":\"updated\",\"sex\":\"0\"}");
    }

    private ObjectNode perform(String label, String token, MockHttpServletRequestBuilder builder) throws Exception {
        clearInvocations(dependencies);
        // 进程内 Sa-Token 上下文与 servlet 请求读取同一请求头，每次使用新的请求存储。
        SaRequest request = mock(SaRequest.class);
        if (token != null) {
            String header = "Bearer " + token;
            builder.header("Authorization", header);
            when(request.getHeader("Authorization")).thenReturn(header);
        }
        SaTokenContextForThreadLocalStaff.setModelBox(request, mock(SaResponse.class), new SaStorageForMock());
        var result = mvc.perform(builder.accept(MediaType.APPLICATION_JSON)).andReturn();
        var req = result.getRequest();
        assertNull(req.getAttribute(SecurityUtils.LOGIN_USER_ATTRIBUTE));
        assertNull(req.getAttribute("PERMISSION_CONTEXT"));
        assertNull(RequestContextHolder.getRequestAttributes());
        var response = result.getResponse();
        var body = json.readTree(response.getContentAsString(StandardCharsets.UTF_8));
        JsonNode data = body.path("data");
        ObjectNode row = json.createObjectNode().put("case", label).put("method", req.getMethod())
                .put("path", req.getRequestURI()).put("http", response.getStatus()).put("code", body.path("code").asInt())
                .put("routed", result.getHandler() != null).put("cleared", true)
                .put("exception", result.getResolvedException() == null ? "" : result.getResolvedException().getClass().getSimpleName())
                .put("msg", body.path("msg").asText()).put("change", body.path("needChangePwd").asBoolean())
                .put("old", mockingDetails(legacy).getInvocations().size())
                .put("user", calls(users, "selectUserById")).put("permissions", calls(menus, "selectMenuPermsByUserId"))
                .put("insert", calls(scenes, "insertScene")).put("menu", calls(menus, "selectMenuList"))
                .put("profile", calls(social, "selectUserSocialProfile")).put("config", calls(configs, "insertConfig"))
                .put("updateProfile", calls(users, "updateUserProfile")).put("updateRole", calls(roles, "updateRole"))
                .put("reload", calls(users, "selectUserByUserName"));
        if (row.path("insert").asInt() > 0) {
            Scene value = argument(scenes, "insertScene", 0);
            row.put("owner", value.getUserId()).put("name", value.getUserName()).put("scene", value.getSceneName());
        }
        if (row.path("menu").asInt() > 0) {
            Long id = argument(menus, "selectMenuList", 1);
            row.put("menuUser", id).put("rows", data.size());
        }
        if (row.path("profile").asInt() > 0) {
            row.put("owner", data.path("userId").asLong()).put("name", data.path("userName").asText())
                    .put("dept", data.path("deptId").asLong()).put("roles", body.path("roleGroup").asText())
                    .put("posts", body.path("postGroup").asText()).put("social", body.path("socialGroup").isArray())
                    .put("wxBind", body.path("wxBind").asBoolean(true));
        }
        if (row.path("config").asInt() > 0) {
            SysConfig value = argument(configs, "insertConfig", 0);
            row.put("creator", value.getCreateBy());
        }
        if (row.path("updateProfile").asInt() > 0) {
            SysUser value = argument(users, "updateUserProfile", 0);
            row.put("owner", value.getUserId()).put("name", value.getUserName()).put("nick", value.getNickName());
        }
        if (row.path("updateRole").asInt() > 0) {
            SysRole value = argument(roles, "updateRole", 0);
            row.put("editor", value.getUpdateBy()).put("roleId", value.getRoleId());
        }
        if (req.getRequestURI().equals("/fixture/identity")) row.set("identity", data);
        System.out.println("R39-HTTP " + row);
        return row;
    }

    private void check(ObjectNode row, int http, int code) {
        assertEquals(http, row.path("http").asInt());
        assertEquals(code, row.path("code").asInt());
        assertEquals(0, row.path("old").asInt());
        if (code == 401 || code == 403) {
            for (String key : List.of("menu", "insert", "profile", "config", "updateProfile", "updateRole", "reload")) {
                assertEquals(key, 0, row.path(key).asInt());
            }
            assertEquals(code == 403 && http == 200, row.path("routed").asBoolean());
        } else {
            assertTrue(row.path("routed").asBoolean());
            assertEquals("", row.path("exception").asText());
            assertEquals(1, row.path("user").asInt());
            assertEquals(1, row.path("permissions").asInt());
        }
    }

    @Test public void noLegacyEntry() throws Exception { representative("absent"); }

    @Test public void legacyEntryHasNoUser() throws Exception {
        when(legacy.getCacheObject(CacheConstants.LOGIN_USERID_KEY + ID)).thenReturn(new LoginUser());
        representative("empty-user");
    }

    @Test public void legacyEntryCannotReplaceTheCurrentIdentity() throws Exception {
        LoginUser old = new LoginUser(81L, 82L, "zh-CN", account(81L, "old-owner", 82L), Set.of());
        when(legacy.getCacheObject(CacheConstants.LOGIN_USERID_KEY + ID)).thenReturn(old);
        representative("different");
    }

    @Test public void legacyCacheIsUnavailable() throws Exception {
        when(legacy.getCacheObject(CacheConstants.LOGIN_USERID_KEY + ID)).thenThrow(new IllegalStateException("offline"));
        representative("unavailable");
    }

    private void representative(String label) throws Exception {
        // 先保留各入口的独立结果，避免一个失败掩盖下一条请求。
        var scene = perform(label, first, scene());
        var menu = perform(label, first, get(MENU));
        var profile = perform(label, first, get(PROFILE));
        var config = perform(label, first, config());
        var identity = perform(label, first, get("/fixture/identity"));
        for (var row : List.of(scene, menu, profile, config, identity)) check(row, 200, 200);
        assertEquals(1, scene.path("insert").asInt());
        assertEquals("light", scene.path("scene").asText());
        assertEquals(1, menu.path("menu").asInt());
        assertEquals(ID, menu.path("menuUser").asLong());
        assertEquals(1, menu.path("rows").asInt());
        assertEquals(1, profile.path("profile").asInt());
        assertEquals("role-39", profile.path("roles").asText());
        assertEquals("post-39", profile.path("posts").asText());
        assertTrue(profile.path("social").asBoolean());
        assertFalse(profile.path("wxBind").asBoolean());
        assertEquals(DEPT, profile.path("dept").asLong());
        for (var row : List.of(scene, profile)) {
            assertEquals(ID, row.path("owner").asLong());
            assertEquals(NAME, row.path("name").asText());
        }
        assertEquals(1, config.path("config").asInt());
        assertEquals(NAME, config.path("creator").asText());
        JsonNode details = identity.path("identity");
        assertTrue(details.path("current").asBoolean());
        assertEquals(ID, details.path("id").asLong());
        assertEquals(DEPT, details.path("dept").asLong());
        assertEquals(NAME, details.path("name").asText());
        assertEquals("en-US", details.path("language").asText());
    }

    @Test public void permissionsAreRecheckedAndRestoredPerRequest() throws Exception {
        grants = Set.of();
        for (String token : List.of(first, second)) {
            for (var request : List.of(scene(), get(MENU), config(), role())) {
                var row = perform(token.equals(first) ? "revoked-en" : "revoked-zh", token, request);
                check(row, 200, 403);
                assertEquals("NotPermissionException", row.path("exception").asText());
                assertEquals(token.equals(first) ? "Permission denied. Contact your administrator."
                        : "没有权限，请联系管理员授权", row.path("msg").asText());
                verifyNoInteractions(scenes, roles, configs);
            }
        }
        grants = GRANTS;
        var restored = perform("restored", first, get(MENU));
        check(restored, 200, 200);
        assertEquals(ID, restored.path("menuUser").asLong());
    }

    @Test public void missingSessionAndPasswordChangeDoNotReachBusinessMethods() throws Exception {
        String restricted = issue("en-US", true);
        for (var request : List.of(scene(), get(MENU), get(PROFILE), config(), profile(), role())) {
            var row = perform("anonymous", null, request.header(Constants.LANGUAGE, "en"));
            check(row, 200, 401);
            assertEquals("Please log in and try again", row.path("msg").asText());
        }
        for (var request : List.of(scene(), get(MENU), config(), profile(), role())) {
            var row = perform("change-required", restricted, request);
            check(row, 403, 403);
            assertTrue(row.path("change").asBoolean());
            assertEquals("Change the factory default password first.", row.path("msg").asText());
        }
        check(perform("unknown", "not-issued", get(PROFILE)), 200, 401);
        var allowed = perform("change-allowed", restricted, get(PROFILE));
        SaTokenContextForThreadLocalStaff.setModelBox(mock(SaRequest.class), mock(SaResponse.class), new SaStorageForMock());
        ServiceException error = assertThrows(ServiceException.class, new BaseController()::getLoginUser);
        assertEquals(Integer.valueOf(401), error.getCode());
        check(allowed, 200, 200);
        assertEquals(NAME, allowed.path("name").asText());
    }

    @Test public void renewalLogoutAndDisabledAccountAreIsolated() throws Exception {
        var a = TestSaToken.find(first);
        var b = TestSaToken.find(second);
        long untouched = b.getExpireTime();
        a.setExpireTime(System.currentTimeMillis() + 60_000);
        StpUtil.renewTimeout(first, 60);
        var renewed = perform("renew", first, get("/fixture/identity"));
        assertTrue(StpUtil.getTokenTimeout(first) > 60);
        assertEquals(untouched, TestSaToken.find(second).getExpireTime().longValue());
        tokens.delLoginUser(first);
        check(perform("logged-out", first, scene()), 200, 401);
        assertNull(TestSaToken.find(first));
        var remaining = perform("other-session", second, get("/fixture/identity"));
        SysUser disabled = account(ID, NAME, DEPT);
        disabled.setStatus("1");
        when(users.selectUserById(ID)).thenReturn(disabled);
        check(perform("disabled", second, get(MENU)), 200, 401);
        assertNull(TestSaToken.find(second));
        check(renewed, 200, 200);
        check(remaining, 200, 200);
        assertEquals("en-US", renewed.path("identity").path("language").asText());
        assertEquals("zh-CN", remaining.path("identity").path("language").asText());
    }

    @Test public void profileRefreshesOnlyTheSubmittingSession() throws Exception { update(false, true); }
    @Test public void failedProfileWriteDoesNotRenewTheSession() throws Exception { update(false, false); }
    @Test public void roleRefreshesOnlyTheSubmittingSession() throws Exception { update(true, true); }
    @Test public void failedRoleWriteDoesNotRenewTheSession() throws Exception { update(true, false); }

    private void update(boolean role, boolean success) throws Exception {
        // 使用会话时间标记区分显式续期与内存 DAO 中对象引用上的普通字段变动。
        TestSaToken.find(first).setLoginTime(1L);
        TestSaToken.find(second).setLoginTime(2L);
        when(roles.updateRole(any())).thenReturn(success ? 1 : 0);
        when(users.updateUserProfile(any())).thenReturn(success ? 1 : 0);
        SysRole refreshedRole = new SysRole(47L);
        refreshedRole.setStatus("0");
        SysUser refreshed = account(ID, NAME, DEPT);
        refreshed.setRoles(List.of(refreshedRole));
        when(users.selectUserByUserName(NAME)).thenReturn(refreshed);
        when(menus.selectMenuPermsByRoleId(47L)).thenReturn(Set.of("system:menu:list"));
        var row = perform(success ? "update-ok" : "update-zero", first, role ? role() : profile());
        var current = TestSaToken.find(first);
        var other = TestSaToken.find(second);
        boolean renewed = current.getLoginTime() > 1L;
        boolean isolated = other.getLoginTime() == 2L && "at-issue".equals(other.getUsername())
                && "initial".equals(other.getUser().getNickName()) && other.getPermissions().isEmpty();
        System.out.println("R39-REFRESH " + json.createObjectNode().put("role", role).put("success", success)
                .put("renewed", renewed).put("isolated", isolated).put("currentNick", current.getUser().getNickName())
                .put("permissions", current.getPermissions().size()));
        // 下一次认证会重载用户，必须在此之前检查本次会话的即时值。
        if (!role) assertEquals(success ? "updated" : "initial", current.getUser().getNickName());
        var next = !role && !success ? perform("after-zero", first, get(PROFILE)) : null;
        check(row, 200, success ? 200 : 500);
        assertEquals(success, renewed);
        assertTrue(isolated);
        assertTrue(first.equals(current.getToken()) && second.equals(other.getToken()));
        assertEquals(ID, current.getUserId().longValue());
        assertEquals("en-US", current.getLanguage());
        assertEquals("zh-CN", other.getLanguage());
        if (role) {
            verify(roles).checkRoleAllowed(any());
            verify(roles).checkRoleDataScope(47L);
            assertEquals(1, row.path("updateRole").asInt());
            assertEquals(NAME, row.path("editor").asText());
            assertEquals(47L, row.path("roleId").asLong());
            verify(users, times(success ? 1 : 0)).selectUserByUserName(NAME);
            verify(menus, times(success ? 1 : 0)).selectMenuPermsByRoleId(47L);
            assertEquals(success ? Set.of("system:menu:list") : GRANTS, current.getPermissions());
        } else {
            assertEquals(1, row.path("updateProfile").asInt());
            assertEquals(ID, row.path("owner").asLong());
            assertTrue(row.path("name").isNull());
            assertEquals("updated", row.path("nick").asText());
            if (!success) {
                check(next, 200, 200);
                assertEquals("initial", TestSaToken.find(first).getUser().getNickName());
            }
        }
    }
}
