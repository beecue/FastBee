package com.fastbee.security;

import cn.dev33.satoken.SaManager;
import cn.dev33.satoken.exception.SaTokenException;
import cn.dev33.satoken.serializer.SaSerializerTemplate;
import cn.dev33.satoken.serializer.impl.SaSerializerTemplateForJdkUseBase64;
import cn.dev33.satoken.session.SaSession;
import cn.dev33.satoken.stp.StpUtil;
import com.fastbee.common.constant.Constants;
import com.fastbee.common.core.domain.entity.SysUser;
import com.fastbee.common.core.domain.model.LoginUser;
import com.fastbee.common.core.domain.model.MqttClientPrincipal;
import com.fastbee.common.core.redis.RedisCache;
import com.fastbee.common.utils.SecurityUtils;
import com.fastbee.framework.config.SecurityConfig;
import com.fastbee.framework.web.service.ClientTokenService;
import com.fastbee.framework.web.service.SysPermissionService;
import com.fastbee.framework.web.service.TokenService;
import com.fastbee.iot.domain.Device;
import com.fastbee.iot.mapper.DeviceMapper;
import com.fastbee.iot.mapper.DeviceUserMapper;
import com.fastbee.mqtt.acl.MqttAccessControl;
import com.fastbee.mqtt.auth.AuthService;
import com.fastbee.system.mapper.SysUserMapper;
import com.fastbee.system.service.ISysUserService;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.SignatureAlgorithm;
import org.junit.*;
import org.springframework.boot.devtools.restart.classloader.RestartClassLoader;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.context.request.RequestContextHolder;
import java.net.URL;
import java.util.*;
import java.util.concurrent.TimeUnit;
import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

public class SaTokenSessionTest {
    private static final String HASH = SecurityUtils.encryptPassword("ChangedPassword!");
    private TestMessages messages;
    private ISysUserService users;
    private TokenService tokens;
    private SysUser current;
    @Test public void bootstrapRequiresMatchingRevision() {
        for (String phase : Arrays.asList("N", "P", "R", "C", "n", "?", null)) {
            for (Integer revision : Arrays.asList(null, 0, 1, 2, 3)) {
                boolean expected = Set.of("N:null", "P:null", "R:1", "R:2", "C:1").contains(phase + ":" + revision);
                assertEquals(expected, new SysUserMapper.BootstrapState(phase, revision).valid());
            }
        }
    }

    @Test public void sipDeliveryRequiresMatchingDestinationPhaseAndTicket() {
        String ticket = UUID.randomUUID().toString();
        for (String store : Arrays.asList("taos", "influx", "iotdb", "mysql", "TAOS", "taos ", null)) {
            boolean external = store != null && Set.of("taos", "influx", "iotdb").contains(store);
            for (String phase : Arrays.asList("P", "I", "D", "?", null)) {
                assertEquals(external && "P".equals(phase), DeviceMapper.validSipDelivery(store, phase, null));
                assertEquals(external && ("I".equals(phase) || "D".equals(phase)),
                        DeviceMapper.validSipDelivery(store, phase, ticket));
                for (String invalid : List.of("", ticket.substring(1), ticket + "0", "测".repeat(36))) {
                    assertFalse(DeviceMapper.validSipDelivery(store, phase, invalid));
                }
            }
        }
    }

    @Before public void setup() throws Exception {
        messages=new TestMessages();
        TestSaToken.start(); RequestContextHolder.resetRequestAttributes();
        users = mock(ISysUserService.class); current = user(HASH);
        when(users.selectUserById(42L)).thenAnswer(call -> current);
        SysPermissionService permissions = mock(SysPermissionService.class);
        when(permissions.getMenuPermission(any())).thenReturn(Set.of("iot:device:list"));
        tokens = new TokenService();
        TestSaToken.useOrdinaryAccount(tokens);
        ReflectionTestUtils.setField(tokens,"userService",users);
        ReflectionTestUtils.setField(tokens,"permissionService",permissions);
        ReflectionTestUtils.setField(tokens,"expireTime",30);
    }
    @After public void cleanup() throws Exception { TestSaToken.clear(); RequestContextHolder.resetRequestAttributes(); messages.close(); }
    private static SysUser user(String password) {
        SysUser u = new SysUser(42L); u.setUserName("owner"); u.setDeptId(1L); u.setStatus("0"); u.setDelFlag("0");
        u.setPassword(password); u.setRoles(new ArrayList<>()); return u;
    }
    private LoginUser login() { return new LoginUser(42L,1L,user(current.getPassword()),Set.of("iot:device:list")); }
    @Test public void issuesIndependentOpaqueSessionsAndPreservesBearerContract() {
        String first=tokens.createToken(login()), second=tokens.createToken(login());
        assertNotEquals(first,second); assertFalse(first.contains("."));
        assertEquals(Long.valueOf(42),tokens.getLoginUserByToken(first).getUserId());
        assertEquals(first,tokens.getLoginUserByToken(Constants.TOKEN_PREFIX+first).getToken());
        assertNotNull(tokens.getLoginUserByToken(second));
    }
    @Test public void rejectsLegacySignedJwtAndMissingOrUnknownTokensWithoutCacheFallback() {
        String old=Jwts.builder().claim(Constants.LOGIN_USER_KEY,"legacy-session")
                .signWith(SignatureAlgorithm.HS512,"local-old-token-regression-signing-key").compact();
        assertNull(tokens.getLoginUserByToken(old)); assertNull(tokens.getLoginUserByToken(null));
        assertNull(tokens.getLoginUserByToken("unknown")); verifyNoInteractions(users);
    }
    @Test public void logoutRevokesOnlyThePresentedSessionAndOtherClientsRemainLoggedIn() {
        String first=tokens.createToken(login()), second=tokens.createToken(login());
        tokens.delLoginUser(first); assertNull(tokens.getLoginUserByToken(first));
        assertNull(StpUtil.getLoginIdByToken(first)); assertNotNull(tokens.getLoginUserByToken(second));
    }
    @Test public void sdkExpiryStopsExplicitLookupWithoutAServletContext() throws Exception {
        String token=tokens.createToken(login()); StpUtil.renewTimeout(token,1);
        Thread.sleep(1200); assertNull(tokens.getLoginUserByToken(token));
        assertNull(RequestContextHolder.getRequestAttributes());
    }
    @Test public void disabledAndDeletedAccountsInvalidateTheirSessions() {
        String token=tokens.createToken(login()); current.setStatus("1");
        assertNull(tokens.getLoginUserByToken(token)); assertNull(StpUtil.getLoginIdByToken(token));
        current=user(HASH); token=tokens.createToken(login()); current.setDelFlag("2");
        assertNull(tokens.getLoginUserByToken(token));
    }
    @Test public void passwordChangeInvalidatesOldSessionWhileTheUpdatedCurrentSessionCanRefresh() {
        LoginUser own=login(); String first=tokens.createToken(own), second=tokens.createToken(login());
        current=user(SecurityUtils.encryptPassword("NewChangedPassword!"));
        own.getUser().setPassword(current.getPassword()); tokens.setLoginUser(own);
        assertNotNull(tokens.getLoginUserByToken(first)); assertNull(tokens.getLoginUserByToken(second));
    }
    @Test public void missingUserOrSessionPrincipalMismatchFailsClosed() {
        String token=tokens.createToken(login());
        LoginUser foreign=new LoginUser(99L,1L,user(HASH),Set.of()); foreign.setToken(token);
        StpUtil.getStpLogic().getTokenSessionByToken(token,false).set(Constants.LOGIN_USER_KEY,foreign);
        assertNull(tokens.getLoginUserByToken(token));
        String deleted=tokens.createToken(login()); current=null; assertNull(tokens.getLoginUserByToken(deleted));
    }
    @Test public void mqttAuthenticatesTheActualOpaqueTokenAndChecksRevocationOnEveryOperation() throws Exception {
        String token=tokens.createToken(login()); AuthService auth=new AuthService();
        ReflectionTestUtils.setField(auth,"tokenService",tokens); ReflectionTestUtils.setField(auth,"userService",users);
        MqttClientPrincipal principal=auth.authenticate("web-local-test","browser",token);
        assertNotNull(principal); assertEquals(token,principal.getSessionId());
        assertEquals(Long.valueOf(42),principal.getUserId()); assertNull(RequestContextHolder.getRequestAttributes());
        Device device=new Device(); device.setDeviceId(9L); device.setProductId(41L); device.setUserId(42L);
        DeviceMapper devices=mock(DeviceMapper.class); when(devices.selectDeviceBySerialNumber("device")).thenReturn(device);
        MqttAccessControl acl=new MqttAccessControl(); ReflectionTestUtils.setField(acl,"authService",auth);
        ReflectionTestUtils.setField(acl,"deviceMapper",devices); ReflectionTestUtils.setField(acl,"deviceUserMapper",mock(DeviceUserMapper.class));
        assertTrue(acl.canPublish(principal,"/41/device/monitor/get")); assertTrue(acl.canSubscribe(principal,"/41/device/#"));
        tokens.delLoginUser(token);
        assertFalse(acl.canPublish(principal,"/41/device/monitor/get")); assertFalse(acl.canSubscribe(principal,"/41/device/#"));
        assertNull(auth.authenticate("phone-local-test","browser",token));
    }
    @Test public void mqttRejectsFreshDefaultPasswordAndPasswordChangeOnExistingConnection() {
        AuthService auth=new AuthService(); ReflectionTestUtils.setField(auth,"tokenService",tokens); ReflectionTestUtils.setField(auth,"userService",users);
        String token=tokens.createToken(login()); MqttClientPrincipal principal=auth.authenticate("web-current","browser",token);
        assertNotNull(principal); current=user(SecurityUtils.encryptPassword("ChangedAgain!")); assertNull(auth.currentWebUser(principal));
        current=user(SecurityUtils.encryptPassword("123456")); token=tokens.createToken(login());
        assertNull(auth.authenticate("phone-default","browser",token));
    }
    @Test public void onlineMonitoringAndAdministratorForceLogoutUseTheActualPlatformSession() {
        String first=tokens.createToken(login()), second=tokens.createToken(login());
        assertEquals(2,tokens.getOnlineUsers().size());
        var controller=new com.fastbee.web.controller.monitor.SysUserOnlineController();
        ReflectionTestUtils.setField(controller,"tokenService",tokens);
        ReflectionTestUtils.setField(controller,"userOnlineService",new com.fastbee.system.service.impl.SysUserOnlineServiceImpl());
        assertEquals(2,controller.list(null,null).getRows().size());
        assertEquals(200,controller.forceLogout(first).get("code"));
        assertNull(tokens.getLoginUserByToken(first)); assertNotNull(tokens.getLoginUserByToken(second));
        assertEquals(1,tokens.getOnlineUsers().size());
    }
    @Test public void renewalExtendsOnlyAValidSessionAndCannotReviveALoggedOutToken() {
        LoginUser login=login(); String token=tokens.createToken(login); StpUtil.renewTimeout(token,60);
        login.setExpireTime(System.currentTimeMillis()+60_000); tokens.verifyToken(login);
        assertTrue(StpUtil.getTokenTimeout(token)>60); tokens.delLoginUser(token); tokens.setLoginUser(login);
        assertNull(StpUtil.getLoginIdByToken(token));
    }
    @Test public void storageFailureRejectsOnceWithoutLegacyFallbackOrDatabaseLookup() {
        var original=SaManager.getSaTokenDao(); var unavailable=mock(cn.dev33.satoken.dao.SaTokenDao.class);
        when(unavailable.get(anyString())).thenThrow(new IllegalStateException("controlled offline fault"));
        SaManager.setSaTokenDao(unavailable);
        try {
            assertNull(tokens.getLoginUserByToken("opaque-unavailable"));
            verify(unavailable,times(1)).get(anyString()); verifyNoInteractions(users);
        } finally { SaManager.setSaTokenDao(original); }
    }
    @Test public void devToolsRestoresSessionWithCurrentApplicationTypes() throws Exception {
        String token = tokens.createToken(login());
        var session = StpUtil.getStpLogic().getTokenSessionByToken(token, false);
        var original = new SaSerializerTemplateForJdkUseBase64();
        String stored = original.objectToString(session);
        // IDEA 热重启时 Sa-Token 在父加载器中，业务类由新的应用加载器定义。
        var urls = new URL[]{SecurityConfig.class.getProtectionDomain().getCodeSource().getLocation(),
                LoginUser.class.getProtectionDomain().getCodeSource().getLocation()};
        try (var restart = new RestartClassLoader(getClass().getClassLoader(), urls)) {
            var config = restart.loadClass(SecurityConfig.class.getName());
            var loginType = restart.loadClass(LoginUser.class.getName());
            assertNotSame(LoginUser.class, loginType);
            var serializer = (SaSerializerTemplate) config.getMethod("saSessionSerializer")
                    .invoke(config.getConstructor().newInstance());
            var restored = (SaSession) serializer.stringToObject(stored);
            Object value = restored.get(Constants.LOGIN_USER_KEY);
            assertSame(restart, value.getClass().getClassLoader());
            assertSame(loginType, value.getClass());
            assertEquals(token, loginType.getMethod("getToken").invoke(value));
            assertNull(serializer.bytesToObject(null));
            assertThrows(SaTokenException.class, () -> serializer.bytesToObject(new byte[]{1, 2, 3}));
        }
    }

    @Test public void officialRedisAdapterRoundTripsTheCompleteTypedSessionWithoutAConnection() {
        LoginUser login=login(); login.setNeedChangePwd(true); login.setLanguage("en-US");
        com.fastbee.common.core.domain.entity.SysRole role=new com.fastbee.common.core.domain.entity.SysRole();
        role.setRoleId(5L); role.setRoleKey("operator"); role.setStatus("0"); role.setDataScope("5");
        role.setPermissions(Set.of("iot:device:list")); login.getUser().setRoles(List.of(role));
        String token=tokens.createToken(login);
        var session=StpUtil.getStpLogic().getTokenSessionByToken(token,false);
        var redis=mock(org.springframework.data.redis.core.StringRedisTemplate.class);
        @SuppressWarnings("unchecked") org.springframework.data.redis.core.ValueOperations<String,String> values=mock(org.springframework.data.redis.core.ValueOperations.class);
        Map<String,String> storage=new HashMap<>(); when(redis.opsForValue()).thenReturn(values);
        doAnswer(call->{storage.put(call.getArgument(0),call.getArgument(1));return null;})
                .when(values).set(anyString(),anyString(),anyLong(),eq(TimeUnit.SECONDS));
        when(values.get(anyString())).thenAnswer(call->storage.get(call.getArgument(0)));
        var adapter=new cn.dev33.satoken.dao.SaTokenDaoForRedisTemplate(); adapter.stringRedisTemplate=redis;
        adapter.setObject("offline-token-session",session,3600);
        var restored=(cn.dev33.satoken.session.SaSession)adapter.getObject("offline-token-session");
        Object value=restored.get(Constants.LOGIN_USER_KEY); assertTrue(value instanceof LoginUser);
        LoginUser copy=(LoginUser)value; assertNotSame(login,copy); assertEquals(login.getUserId(),copy.getUserId());
        assertEquals(HASH,copy.getUser().getPassword()); assertEquals("en-US",copy.getLanguage());
        assertEquals(Boolean.TRUE,copy.getNeedChangePwd()); assertEquals(login.getPermissions(),copy.getPermissions());
        assertEquals("operator",copy.getUser().getRoles().get(0).getRoleKey());
        assertEquals("5",copy.getUser().getRoles().get(0).getDataScope());
        assertEquals(role.getPermissions(),copy.getUser().getRoles().get(0).getPermissions());
    }
    @Test public void explicitApplicationJwtRemainsSeparateAndRetainsItsSigningAndTtlContract() {
        ClientTokenService clients=new ClientTokenService(); RedisCache cache=mock(RedisCache.class);
        ReflectionTestUtils.setField(clients,"redisCache",cache);
        LoginUser login=login(); String secret="local-independent-client-signing-key";
        String jwt=clients.createToken(login,secret,15);
        var claims=Jwts.parser().setSigningKey(secret).parseClaimsJws(jwt).getBody();
        assertEquals(login.getToken(),claims.get(Constants.LOGIN_USER_KEY));
        verify(cache).setCacheObject(eq("login_tokens:"+login.getToken()),eq(login),eq(15),eq(TimeUnit.MINUTES));
        assertNull(tokens.getLoginUserByToken(jwt)); assertNull(StpUtil.getLoginIdByToken(jwt));
    }
}
