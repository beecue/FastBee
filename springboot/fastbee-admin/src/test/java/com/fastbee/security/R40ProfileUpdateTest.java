package com.fastbee.security;

import cn.dev33.satoken.context.SaTokenContextForThreadLocalStaff;
import cn.dev33.satoken.context.mock.SaStorageForMock;
import cn.dev33.satoken.context.model.SaRequest;
import cn.dev33.satoken.context.model.SaResponse;
import com.fastbee.common.constant.Constants;
import com.fastbee.common.core.domain.entity.SysDept;
import com.fastbee.common.core.domain.entity.SysRole;
import com.fastbee.common.core.domain.entity.SysUser;
import com.fastbee.common.core.domain.model.LoginUser;
import com.fastbee.common.utils.SecurityUtils;
import com.fastbee.framework.config.I18nConfig;
import com.fastbee.framework.config.properties.PermitAllUrlProperties;
import com.fastbee.framework.interceptor.SessionPermissionInterceptor;
import com.fastbee.framework.security.filter.SessionAuthenticationFilter;
import com.fastbee.framework.web.exception.GlobalExceptionHandler;
import com.fastbee.framework.web.service.SysLoginService;
import com.fastbee.framework.web.service.SysPermissionService;
import com.fastbee.framework.web.service.TokenService;
import com.fastbee.iot.service.IUserSocialProfileService;
import com.fastbee.system.mapper.SysUserMapper;
import com.fastbee.system.service.ISysMenuService;
import com.fastbee.system.service.impl.SysUserServiceImpl;
import com.fastbee.web.controller.system.SysProfileController;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.apache.ibatis.builder.xml.XMLMapperBuilder;
import org.apache.ibatis.io.Resources;
import org.apache.ibatis.mapping.BoundSql;
import org.apache.ibatis.mapping.ParameterMapping;
import org.apache.ibatis.session.Configuration;
import org.junit.*;
import org.junit.runners.MethodSorters;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.nio.charset.StandardCharsets;
import java.util.*;

import static org.junit.Assert.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;

/** 真实会话和资料服务，Mapper 只解析动态映射并模拟受影响行数。 */
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
public class R40ProfileUpdateTest {
    private static final long ID = 40L;
    private static final String ACCOUNT = "profile-owner", PATH = "/system/user/profile";
    private static final List<String> FIELDS = List.of("nickName", "email", "phonenumber", "sex");
    private static final Map<String, String> ORIGINAL = Map.of("nickName", "original", "email", "old@example.invalid",
            "phonenumber", "00000000001", "sex", "0");
    private static final Map<String, String> FORM = Map.of("nickName", "updated", "email", "new@example.invalid",
            "phonenumber", "00000000002", "sex", "1");
    private static final Set<String> PERMISSIONS = Set.of("system:menu:list");
    private static final Configuration SQL = new Configuration();
    private final ObjectMapper json = new ObjectMapper();
    private final SysUserMapper mapper = mock(SysUserMapper.class);
    private final SysUserServiceImpl service = spy(new SysUserServiceImpl());
    private final TokenService tokens = spy(new TokenService());
    private final Map<String, String> stored = new HashMap<>(ORIGINAL);
    private final String marker = UUID.randomUUID().toString();
    private final List<String> sequence = new ArrayList<>();
    private final List<Map<String, String>> observed = new ArrayList<>();
    private final List<Long> targets = new ArrayList<>();
    private final ObjectNode record = json.createObjectNode();
    private TestMessages messages;
    private MockMvc mvc;
    private String first, second;
    private boolean separate = true;

    @BeforeClass public static void mapping() throws Exception {
        String path = "mapper/system/SysUserMapper.xml";
        for (Class<?> type : List.of(SysUser.class, SysDept.class, SysRole.class)) SQL.getTypeAliasRegistry().registerAlias(type);
        try (var input = Resources.getResourceAsStream(path)) {
            new XMLMapperBuilder(input, SQL, path, SQL.getSqlFragments()).parse();
        }
    }

    private SysUser account() {
        var user = new SysUser(ID);
        user.setUserName(ACCOUNT);
        user.setDeptId(74L);
        user.setStatus("0");
        user.setDelFlag("0");
        user.setAvatar("original.png");
        user.setPassword(marker);
        user.setLoginIp("192.0.2.40");
        user.setLoginDate(new Date(1000L));
        user.setUpdateBy("original-editor");
        user.setRemark("original-remark");
        user.setLanguage("zh-CN");
        user.setTimeZone("Asia/Shanghai");
        var role = new SysRole(47L);
        role.setStatus("0");
        role.setDataScope("5");
        user.setRoles(List.of(role));
        stored.forEach((key, value) -> SQL.newMetaObject(user).setValue(key, value));
        return user;
    }

    private static Map<String, String> fields(SysUser user) {
        var result = new LinkedHashMap<String, String>();
        for (String key : FIELDS) result.put(key, (String) SQL.newMetaObject(user).getValue(key));
        return result;
    }

    private String issue(String language, boolean restricted) {
        LoginUser login = new LoginUser(ID, 74L, language, account(), PERMISSIONS);
        login.setNeedChangePwd(restricted);
        return tokens.createToken(login);
    }

    @Before public void setup() throws Exception {
        messages = new TestMessages();
        TestSaToken.start();
        RequestContextHolder.resetRequestAttributes();
        ReflectionTestUtils.setField(service, "userMapper", mapper);
        when(mapper.selectUserById(ID)).thenAnswer(i -> account());
        doReturn("fixture").when(service).selectUserRoleGroup(ACCOUNT);
        doReturn("fixture").when(service).selectUserPostGroup(ACCOUNT);
        var menus = mock(ISysMenuService.class);
        when(menus.selectMenuPermsByRoleId(47L)).thenReturn(PERMISSIONS);
        var permissions = new SysPermissionService();
        ReflectionTestUtils.setField(permissions, "menuService", menus);
        ReflectionTestUtils.setField(tokens, "permissionService", permissions);
        ReflectionTestUtils.setField(tokens, "userService", service);
        var controller = new SysProfileController();
        TestSaToken.useOrdinaryAccount(tokens, controller);
        ReflectionTestUtils.setField(controller, "userService", service);
        ReflectionTestUtils.setField(controller, "tokenService", tokens);
        ReflectionTestUtils.setField(controller, "iUserSocialProfileService", mock(IUserSocialProfileService.class));
        mvc = MockMvcBuilders.standaloneSetup(controller)
                .addFilters(new SessionAuthenticationFilter(tokens, PermitAllUrlProperties::new))
                .addInterceptors(new SessionPermissionInterceptor())
                .setLocaleResolver(new I18nConfig().localeResolver())
                .setControllerAdvice(new GlobalExceptionHandler()).build();
        first = issue("en-US", false);
        second = issue("zh-CN", false);
        assertFalse(first.equals(second));
    }

    @After public void cleanup() throws Exception {
        TestSaToken.clear();
        RequestContextHolder.resetRequestAttributes();
        messages.close();
    }

    private MockHttpServletRequestBuilder request(String token, MockHttpServletRequestBuilder builder) {
        SaRequest request = mock(SaRequest.class);
        if (token != null) {
            String header = "Bearer " + token;
            builder.header("Authorization", header);
            when(request.getHeader("Authorization")).thenReturn(header);
        }
        SaTokenContextForThreadLocalStaff.setModelBox(request, mock(SaResponse.class), new SaStorageForMock());
        return builder.accept(MediaType.APPLICATION_JSON);
    }

    private void observe(String step, SysUser submitted) {
        SysUser current = SecurityUtils.getLoginUser().getUser();
        sequence.add(step);
        targets.add(submitted.getUserId());
        observed.add(fields(current));
        separate &= submitted != current;
    }

    private List<String> inspect(SysUser user) {
        BoundSql bound = SQL.getMappedStatement(SysUserMapper.class.getName() + ".updateUser").getBoundSql(user);
        List<String> names = bound.getParameterMappings().stream().map(ParameterMapping::getProperty).toList();
        String sql = bound.getSql().replaceAll("\\s+", " ").trim();
        record.put("sql", sql).put("target", user.getUserId());
        record.set("parameters", json.valueToTree(names));
        record.set("values", json.valueToTree(fields(user)));
        assertTrue(sql.endsWith("update_time = current_timestamp where user_id = ?"));
        assertEquals("userId", names.get(names.size() - 1));
        assertEquals(ID, user.getUserId().longValue());
        return names;
    }

    private void dependencies(String kind) {
        doAnswer(i -> { observe("phone", i.getArgument(0)); return i.callRealMethod(); })
                .when(service).checkPhoneUnique(any());
        doAnswer(i -> { observe("email", i.getArgument(0)); return i.callRealMethod(); })
                .when(service).checkEmailUnique(any());
        doAnswer(i -> { observe("write", i.getArgument(0)); return i.callRealMethod(); })
                .when(service).updateUserProfile(any());
        when(mapper.checkPhoneUnique(anyString())).thenReturn(new SysUser(kind.equals("phone") ? 84L : ID));
        when(mapper.checkEmailUnique(anyString())).thenReturn(new SysUser(kind.equals("email") ? 84L : ID));
        when(mapper.updateUser(any())).thenAnswer(i -> {
            SysUser user = i.getArgument(0);
            var names = inspect(user);
            record.put("profileOnly", user.getUserName() == null && user.getDeptId() == null
                    && user.getRoles() == null && user.getRoleIds() == null && user.getPostIds() == null
                    && user.getStatus() == null && user.getLanguage() == null && user.getTimeZone() == null);
            if (kind.equals("exception")) throw new IllegalStateException("controlled write error");
            if (kind.equals("zero")) return 0;
            // 仅模拟实际映射选中的资料列，下一次认证读取独立对象。
            fields(user).forEach((k, v) -> { if (names.contains(k)) stored.put(k, v); });
            return 1;
        });
    }

    private void assertAccount(LoginUser login, String language, String token) {
        assertTrue(token.equals(login.getToken()));
        assertEquals(language, login.getLanguage());
        assertEquals(PERMISSIONS, login.getPermissions());
        var user = login.getUser();
        assertEquals(ID, user.getUserId().longValue());
        assertEquals(ACCOUNT, user.getUserName());
        assertEquals(74L, user.getDeptId().longValue());
        assertEquals("0", user.getStatus());
        assertEquals("0", user.getDelFlag());
        assertEquals("original.png", user.getAvatar());
        assertTrue(marker.equals(user.getPassword()));
        assertEquals("192.0.2.40", user.getLoginIp());
        assertEquals(new Date(1000L), user.getLoginDate());
        assertEquals("original-editor", user.getUpdateBy());
        assertEquals("original-remark", user.getRemark());
        assertEquals("zh-CN", user.getLanguage());
        assertEquals("Asia/Shanghai", user.getTimeZone());
        assertEquals(47L, user.getRoles().get(0).getRoleId().longValue());
        assertEquals("5", user.getRoles().get(0).getDataScope());
    }

    private static String message(String kind, boolean english) {
        return switch (kind) {
            case "phone" -> english ? "Failed to modify user [profile-owner], mobile phone number already exists"
                    : "修改用户[profile-owner]失败，手机号码已存在";
            case "email" -> english ? "Failed to modify user [profile-owner], and the email account already exists"
                    : "修改用户[profile-owner]失败，邮箱账号已存在";
            case "zero" -> english ? "If the personal information is abnormal, contact the administrator" : "修改个人信息异常，请联系管理员";
            case "exception" -> "controlled write error";
            default -> "操作成功";
        };
    }

    private void exercise(String label, String kind, String lang, ObjectNode input, boolean nearExpiry) throws Exception {
        dependencies(kind);
        LoginUser current = TestSaToken.find(first);
        LoginUser other = TestSaToken.find(second);
        current.setLoginTime(1L);
        other.setLoginTime(2L);
        if (nearExpiry) current.setExpireTime(System.currentTimeMillis() + 60_000);
        clearInvocations(tokens);
        var put = put(PATH).header(Constants.LANGUAGE, lang).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsBytes(input));
        var response = mvc.perform(request(first, put)).andReturn();
        var body = json.readTree(response.getResponse().getContentAsString(StandardCharsets.UTF_8));
        var immediate = TestSaToken.find(first);
        var otherNow = TestSaToken.find(second);
        boolean success = "ok".equals(kind);
        var expected = new HashMap<>(ORIGINAL);
        List<String> params = new ArrayList<>();
        List<String> order = new ArrayList<>();
        if (!input.path("phonenumber").asText("").isBlank()) order.add("phone");
        if (!kind.equals("phone") && !input.path("email").asText("").isBlank()) order.add("email");
        boolean write = !kind.equals("phone") && !kind.equals("email");
        if (write) order.add("write");
        for (String key : FIELDS) {
            if (!input.hasNonNull(key)) continue;
            String value = input.get(key).asText();
            if (value.isEmpty() && (key.equals("nickName") || key.equals("sex"))) continue;
            params.add(key);
            if (success) expected.put(key, value);
        }
        params.add("userId");
        record.put("case", label).put("lang", lang).put("kind", kind).put("nearExpiry", nearExpiry);
        record.set("input", input);
        record.put("http", response.getResponse().getStatus()).put("exception", response.getResolvedException() == null
                ? "" : response.getResolvedException().getClass().getSimpleName());
        record.set("body", body);
        record.set("sequence", json.valueToTree(sequence));
        record.set("ids", json.valueToTree(targets));
        record.set("during", json.valueToTree(observed));
        record.set("immediate", json.valueToTree(fields(immediate.getUser())));
        record.set("other", json.valueToTree(fields(otherNow.getUser())));
        record.put("separate", separate).put("explicit", calls("setLoginUser")).put("totalRefresh", calls("refreshToken"));
        record.put("currentRenewed", immediate.getLoginTime() > 1L).put("otherRenewed", otherNow.getLoginTime() > 2L);
        // 在下一次认证之前就断言。即使旧实现失败，也在 finally 中独立记下再次认证的读数。
        try {
            assertEquals(expected, fields(immediate.getUser()));
            assertEquals(ORIGINAL, fields(otherNow.getUser()));
            assertEquals(2L, otherNow.getLoginTime().longValue());
            assertAccount(immediate, "en-US", first);
            assertAccount(otherNow, "zh-CN", second);
            assertTrue(separate);
            assertEquals(order, sequence);
            assertEquals(Collections.nCopies(order.size(), ID), targets);
            assertEquals(Collections.nCopies(order.size(), ORIGINAL), observed);
            assertEquals(200, response.getResponse().getStatus());
            assertEquals(success ? 200 : 500, body.path("code").asInt());
            assertEquals(message(kind, lang.startsWith("en")), body.path("msg").asText());
            assertEquals(2, body.size());
            assertEquals(kind.equals("exception") ? "IllegalStateException" : "", record.path("exception").asText());
            assertEquals(success ? 1 : 0, calls("setLoginUser"));
            assertEquals((nearExpiry ? 1 : 0) + (success ? 1 : 0), calls("refreshToken"));
            assertEquals(nearExpiry || success, immediate.getLoginTime() > 1L);
            verify(mapper, times(write ? 1 : 0)).updateUser(any());
            if (write) {
                assertTrue(record.path("profileOnly").asBoolean());
                assertEquals(json.valueToTree(params), record.get("parameters"));
                for (String field : FIELDS) {
                    assertEquals(input.path(field).asText(null), record.path("values").path(field).asText(null));
                }
            }
        } finally {
            var read = mvc.perform(request(first, get(PATH))).andReturn();
            var data = json.readTree(read.getResponse().getContentAsString(StandardCharsets.UTF_8));
            record.put("nextHttp", read.getResponse().getStatus()).put("nextCode", data.path("code").asInt());
            record.set("next", json.valueToTree(fields(TestSaToken.find(first).getUser())));
            record.set("otherNext", json.valueToTree(fields(TestSaToken.find(second).getUser())));
            System.out.println("R40-PUT " + record);
        }
        assertEquals(200, record.path("nextHttp").asInt());
        assertEquals(200, record.path("nextCode").asInt());
        assertEquals(json.valueToTree(expected), record.get("next"));
        assertEquals(json.valueToTree(ORIGINAL), record.get("otherNext"));
    }

    private int calls(String name) {
        return (int) mockingDetails(tokens).getInvocations().stream()
                .filter(i -> name.equals(i.getMethod().getName())).count();
    }

    private ObjectNode form() { return json.valueToTree(FORM); }

    private ObjectNode extra() {
        var data = form().put("userId", 84).put("userName", "not-owner").put("deptId", 84)
                .put("avatar", "not-owner.png").put("status", "1").put("remark", "untrusted")
                .put("updateBy", "not-owner").put("language", "en-US").put("timeZone", "UTC");
        data.putArray("roleIds").add(84);
        data.putArray("postIds").add(84);
        return data;
    }

    @Test public void a01ZeroRows() throws Exception { exercise("zero", "zero", "en-US", form(), false); }
    @Test public void a02ZeroRowsNearExpiry() throws Exception { exercise("zero-renew", "zero", "zh-CN", form(), true); }
    @Test public void b01PhoneZh() throws Exception { exercise("phone-zh", "phone", "zh-CN", form(), false); }
    @Test public void b02PhoneEn() throws Exception { exercise("phone-en", "phone", "en-US", form(), false); }
    @Test public void b03EmailZh() throws Exception { exercise("email-zh", "email", "zh-CN", form(), false); }
    @Test public void b04EmailEn() throws Exception { exercise("email-en", "email", "en-US", form(), false); }
    @Test public void b05PhoneExtra() throws Exception { exercise("phone-extra", "phone", "zh-CN", extra(), false); }
    @Test public void b06EmailExtra() throws Exception { exercise("email-extra", "email", "en-US", extra(), false); }
    @Test public void c01ExceptionZh() throws Exception { exercise("throw-zh", "exception", "zh-CN", form(), false); }
    @Test public void c02ExceptionEn() throws Exception { exercise("throw-en", "exception", "en-US", form(), false); }
    @Test public void d01Success() throws Exception { exercise("valid", "ok", "zh-CN", form(), false); }
    @Test public void d02Extra() throws Exception { exercise("extra", "ok", "en-US", extra(), true); }
    @Test public void d03Omitted() throws Exception { exercise("omitted", "ok", "zh-CN", json.createObjectNode(), false); }
    @Test public void d04Null() throws Exception {
        var input = json.createObjectNode();
        FIELDS.forEach(input::putNull);
        exercise("null", "ok", "en-US", input, false);
    }
    @Test public void d05Empty() throws Exception {
        var input = json.createObjectNode();
        FIELDS.forEach(k -> input.put(k, ""));
        exercise("empty", "ok", "zh-CN", input, false);
    }
    @Test public void d06Mixed() throws Exception {
        exercise("mixed", "ok", "en-US", json.createObjectNode().put("nickName", "new").put("email", "")
                .putNull("phonenumber").put("sex", ""), false);
    }
    @Test public void d07Whitespace() throws Exception {
        exercise("space", "ok", "zh-CN", json.createObjectNode().put("nickName", " ").put("sex", " "), false);
    }
    @Test public void d08VueEmptyContacts() throws Exception {
        exercise("vue-empty", "ok", "en-US", form().put("email", "").put("phonenumber", ""), false);
    }

    @Test public void e01RejectedBeforeValidation() throws Exception {
        tokens.delLoginUser(first);
        String restricted = issue("zh-CN", true);
        clearInvocations(mapper, tokens);
        for (String label : List.of("anonymous", "revoked", "restricted")) {
            boolean change = label.equals("restricted");
            String token = change ? restricted : label.equals("revoked") ? first : null;
            var builder = put(PATH).header(Constants.LANGUAGE, "en-US").contentType(MediaType.APPLICATION_JSON)
                    .content(json.writeValueAsBytes(form()));
            var result = mvc.perform(request(token, builder)).andReturn();
            var body = json.readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8));
            assertNull(result.getHandler());
            assertEquals(change ? 403 : 200, result.getResponse().getStatus());
            assertEquals(change ? 403 : 401, body.path("code").asInt());
            assertEquals(change ? "Change the factory default password first." : "Please log in and try again",
                    body.path("msg").asText());
            verify(service, never()).checkPhoneUnique(any());
            verify(service, never()).checkEmailUnique(any());
            verify(service, never()).updateUserProfile(any());
            verify(mapper, never()).updateUser(any());
            assertEquals(0, calls("setLoginUser"));
            System.out.println("R40-REJECT " + json.createObjectNode().put("case", label)
                    .put("http", result.getResponse().getStatus()).put("writes", 0).set("body", body));
        }
    }

    @Test public void f01LoginRecordKeepsItsDedicatedFields() {
        var login = new SysLoginService();
        ReflectionTestUtils.setField(login, "userService", service);
        var req = new MockHttpServletRequest();
        req.setRemoteAddr("192.0.2.41");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(req));
        login.recordLoginInfo(ID);
        var captor = org.mockito.ArgumentCaptor.forClass(SysUser.class);
        verify(mapper).updateUser(captor.capture());
        var user = captor.getValue();
        assertEquals("192.0.2.41", user.getLoginIp());
        assertNotNull(user.getLoginDate());
        assertEquals(List.of("loginIp", "loginDate", "userId"), inspect(user));
        System.out.println("R40-LOGIN " + record);
    }
}
