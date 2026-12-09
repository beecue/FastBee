package com.fastbee.quartz.util;

import com.fastbee.common.constant.Constants;
import com.fastbee.common.exception.ServiceException;
import com.fastbee.common.utils.StringUtils;
import com.fastbee.common.utils.spring.SpringUtils;
import com.fastbee.quartz.domain.SysJob;
import com.fastbee.quartz.task.RyTask;
import org.springframework.aop.support.AopUtils;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 系统定时任务的调用解析、授权和执行。
 */
public class JobInvokeUtil {
    private static final String RY_TASK_CLASS = RyTask.class.getName();
    private static final String DEVICE_JOB_CLASS = "com.fastbee.data.service.impl.DeviceJob";
    private static final Pattern INVOCATION = Pattern.compile(
            "([A-Za-z_$][\\w$]*(?:\\.[A-Za-z_$][\\w$]*)*)\\.([A-Za-z_$][\\w$]*)(?:\\s*\\((.*)\\))?",
            Pattern.DOTALL);
    private static final Pattern INTEGER = Pattern.compile("[+-]?[0-9]+");
    private static final Pattern LONG = Pattern.compile("[+-]?[0-9]+L");
    private static final Pattern DOUBLE = Pattern.compile("[+-]?(?:[0-9]+(?:\\.[0-9]*)?|\\.[0-9]+)(?:[eE][+-]?[0-9]+)?D");
    private static final Map<String, Class<?>[]> ALLOWED_METHODS = allowedMethods();

    private static Map<String, Class<?>[]> allowedMethods() {
        Map<String, Class<?>[]> methods = new HashMap<>();
        methods.put(RY_TASK_CLASS + ".ryNoParams", new Class<?>[0]);
        methods.put(RY_TASK_CLASS + ".ryParams", new Class<?>[]{String.class});
        methods.put(RY_TASK_CLASS + ".ryMultipleParams",
                new Class<?>[]{String.class, Boolean.class, Long.class, Double.class, Integer.class});
        methods.put(DEVICE_JOB_CLASS + ".updateSipDeviceOnlineStatus", new Class<?>[]{Integer.class});
        methods.put(DEVICE_JOB_CLASS + ".syncDeviceStatus", new Class<?>[0]);
        return Collections.unmodifiableMap(methods);
    }

    public static void validateInvokeTarget(String invokeTarget) {
        validateInvocation(parseInvocation(invokeTarget));
    }

    public static void invokeMethod(SysJob sysJob) throws Exception {
        Invocation invocation = parseInvocation(sysJob.getInvokeTarget());
        String className = validateInvocation(invocation);
        String beanName = RY_TASK_CLASS.equals(className) ? "ryTask" : "deviceJob";
        Object bean = SpringUtils.getBean(beanName);
        if (!className.equals(AopUtils.getTargetClass(bean).getName())) {
            throw new ServiceException("任务Bean类型与允许的任务类不匹配");
        }
        Method method = bean.getClass().getMethod(invocation.method, getMethodParamsType(invocation.arguments));
        method.invoke(bean, getMethodParamsValue(invocation.arguments));
    }

    private static String validateInvocation(Invocation invocation) {
        String className = invocation.target;
        if ("ryTask".equals(className)) {
            className = RY_TASK_CLASS;
        } else if ("deviceJob".equals(className)) {
            className = DEVICE_JOB_CLASS;
        }
        if (!Arrays.asList(Constants.JOB_WHITELIST_STR).contains(className)
                || StringUtils.containsAnyIgnoreCase(className, Constants.JOB_ERROR_STR)) {
            throw new ServiceException("任务调用目标不在允许列表中");
        }
        Class<?>[] expected = ALLOWED_METHODS.get(className + "." + invocation.method);
        if (expected == null || !Arrays.equals(expected, getMethodParamsType(invocation.arguments))) {
            throw new ServiceException("任务调用方法或参数类型不在允许列表中");
        }
        return className;
    }

    private static Invocation parseInvocation(String invokeTarget) {
        if (StringUtils.isBlank(invokeTarget) || invokeTarget.length() > 500) {
            throw new ServiceException("任务调用目标为空或超过500个字符");
        }
        Matcher matcher = INVOCATION.matcher(invokeTarget.trim());
        if (!matcher.matches()) {
            throw new ServiceException("任务调用格式不正确");
        }
        return new Invocation(matcher.group(1), matcher.group(2), parseArguments(matcher.group(3)));
    }

    private static List<Object[]> parseArguments(String parameters) {
        List<Object[]> arguments = new ArrayList<>();
        if (StringUtils.isBlank(parameters)) {
            return arguments;
        }
        char quote = 0;
        int start = 0;
        for (int i = 0; i < parameters.length(); i++) {
            char current = parameters.charAt(i);
            if (quote != 0) {
                if (current == quote) {
                    quote = 0;
                }
            } else if (current == '\'' || current == '"') {
                quote = current;
            } else if (current == ',') {
                arguments.add(parseArgument(parameters.substring(start, i).trim()));
                start = i + 1;
            }
        }
        if (quote != 0) {
            throw new ServiceException("任务字符串参数的引号不完整");
        }
        arguments.add(parseArgument(parameters.substring(start).trim()));
        return arguments;
    }

    private static Object[] parseArgument(String value) {
        if (value.length() >= 2 && (value.charAt(0) == '\'' || value.charAt(0) == '"')) {
            char quote = value.charAt(0);
            if (value.indexOf(quote, 1) != value.length() - 1) {
                throw new ServiceException("任务字符串参数格式不正确");
            }
            return new Object[]{value.substring(1, value.length() - 1), String.class};
        }
        if ("true".equalsIgnoreCase(value) || "false".equalsIgnoreCase(value)) {
            return new Object[]{Boolean.valueOf(value), Boolean.class};
        }
        try {
            if (LONG.matcher(value).matches()) {
                return new Object[]{Long.valueOf(value.substring(0, value.length() - 1)), Long.class};
            }
            if (DOUBLE.matcher(value).matches()) {
                Double number = Double.valueOf(value.substring(0, value.length() - 1));
                if (Double.isFinite(number)) {
                    return new Object[]{number, Double.class};
                }
            }
            if (INTEGER.matcher(value).matches()) {
                return new Object[]{Integer.valueOf(value), Integer.class};
            }
        } catch (NumberFormatException ex) {
            throw new ServiceException("任务数值参数超出允许范围");
        }
        throw new ServiceException("任务参数必须为字符串、布尔值或有效数值");
    }

    public static boolean isValidClassName(String name) {
        return name != null && name.matches("(?:[A-Za-z_$][\\w$]*\\.){2,}[A-Za-z_$][\\w$]*");
    }

    public static String getBeanName(String invokeTarget) {
        return parseInvocation(invokeTarget).target;
    }

    public static String getMethodName(String invokeTarget) {
        return parseInvocation(invokeTarget).method;
    }

    public static List<Object[]> getMethodParams(String invokeTarget) {
        List<Object[]> arguments = parseInvocation(invokeTarget).arguments;
        return arguments.isEmpty() ? null : arguments;
    }

    public static Class<?>[] getMethodParamsType(List<Object[]> methodParams) {
        if (methodParams == null) {
            return new Class<?>[0];
        }
        Class<?>[] types = new Class<?>[methodParams.size()];
        for (int i = 0; i < methodParams.size(); i++) {
            types[i] = (Class<?>) methodParams.get(i)[1];
        }
        return types;
    }

    public static Object[] getMethodParamsValue(List<Object[]> methodParams) {
        if (methodParams == null) {
            return new Object[0];
        }
        Object[] values = new Object[methodParams.size()];
        for (int i = 0; i < methodParams.size(); i++) {
            values[i] = methodParams.get(i)[0];
        }
        return values;
    }

    private static class Invocation {
        private final String target;
        private final String method;
        private final List<Object[]> arguments;

        private Invocation(String target, String method, List<Object[]> arguments) {
            this.target = target;
            this.method = method;
            this.arguments = arguments;
        }
    }
}