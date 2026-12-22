package com.fastbee.security.isolatedhttp;

import java.io.IOException;
import java.net.URL;
import java.net.URLConnection;
import java.net.URLStreamHandler;

/** 仅供测试协议 isolatedhttp 使用。没有绑定当前线程的连接时直接失败。 */
public final class Handler extends URLStreamHandler {
    private static final ThreadLocal<URLConnection> CONNECTION = new ThreadLocal<>();

    public static void bind(URLConnection connection) {
        CONNECTION.set(connection);
    }

    public static void clear() {
        CONNECTION.remove();
    }

    @Override
    protected URLConnection openConnection(URL url) throws IOException {
        URLConnection connection = CONNECTION.get();
        if (connection == null || !url.toExternalForm().equals(connection.getURL().toExternalForm())) {
            throw new IOException("测试连接或请求参数不匹配");
        }
        return connection;
    }
}
