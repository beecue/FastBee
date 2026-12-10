package com.fastbee.common.utils;

import lombok.NoArgsConstructor;

import jakarta.servlet.RequestDispatcher;
import jakarta.servlet.http.HttpServletRequest;
import java.io.PrintWriter;
import java.io.StringWriter;

@NoArgsConstructor
public class ExceptionUtils {


    /** 获取业务异常或Jakarta容器派发的异常，保留业务属性优先级。 */
    public static Throwable getThrowable(HttpServletRequest request) {
        Throwable ex = null;
        if(request.getAttribute("exception") != null) {
            ex = (Throwable)request.getAttribute("exception");
        } else if(request.getAttribute(RequestDispatcher.ERROR_EXCEPTION) != null) {
            ex = (Throwable)request.getAttribute(RequestDispatcher.ERROR_EXCEPTION);
        }

        return ex;
    }

    public static String getStackTraceAsString(Throwable e) {
        if(e == null) {
            return "";
        } else {
            StringWriter stringWriter = new StringWriter();
            e.printStackTrace(new PrintWriter(stringWriter));
            return stringWriter.toString();
        }
    }

    public static boolean isCausedBy(Exception ex, Class... causeExceptionClasses) {
        for(Throwable cause = ex.getCause(); cause != null; cause = cause.getCause()) {
            Class[] var3 = causeExceptionClasses;
            int var4 = causeExceptionClasses.length;

            for(int var5 = 0; var5 < var4; ++var5) {
                Class<? extends Exception> causeClass = var3[var5];
                if(causeClass.isInstance(cause)) {
                    return true;
                }
            }
        }

        return false;
    }

    public static RuntimeException unchecked(Exception e) {
        return e instanceof RuntimeException?(RuntimeException)e:new RuntimeException(e);
    }
}
