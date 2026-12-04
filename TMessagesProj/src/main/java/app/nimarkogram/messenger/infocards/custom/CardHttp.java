/* Modifications Copyright (C) 2026 Ettacent */

package app.nimarkogram.messenger.infocards.custom;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.Proxy;
import java.net.UnknownHostException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.TimeUnit;

import okhttp3.Authenticator;
import okhttp3.Call;
import okhttp3.ConnectionPool;
import okhttp3.CookieJar;
import okhttp3.Dns;
import okhttp3.OkHttpClient;
import okhttp3.Protocol;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;

final class CardHttp {
    static final int MAX_BODY = 128 * 1024;
    private static final int MAX_ADDRESSES = 16;

    private static final class Client {
        static final OkHttpClient BASE = new OkHttpClient.Builder()
                .proxy(Proxy.NO_PROXY)
                .authenticator(Authenticator.NONE)
                .proxyAuthenticator(Authenticator.NONE)
                .cookieJar(CookieJar.NO_COOKIES)
                .followRedirects(false)
                .followSslRedirects(false)
                .retryOnConnectionFailure(false)
                .protocols(Collections.singletonList(Protocol.HTTP_1_1))
                .connectionPool(new ConnectionPool(0, 1, TimeUnit.SECONDS))
                .callTimeout(CardSource.TIMEOUT_MS, TimeUnit.MILLISECONDS)
                .connectTimeout(4, TimeUnit.SECONDS)
                .readTimeout(4, TimeUnit.SECONDS)
                .writeTimeout(4, TimeUnit.SECONDS)
                .build();
    }

    static String fetch(String url, String path, CardSource.Cancellation cancellation) throws IOException {
        java.net.ProxySelector selector = java.net.ProxySelector.getDefault();
        if (selector != null && !acceptsDirectRoute(selector.select(java.net.URI.create(url)))) {
            throw new IOException("Direct card route is unavailable");
        }
        Request request = new Request.Builder().url(url)
                .header("Accept", "application/json")
                .header("Accept-Encoding", "identity")
                .get().build();
        OkHttpClient client = clientFor(request.url().host(), Dns.SYSTEM, cancellation);
        Call call = client.newCall(request);
        cancellation.attach(call::cancel);
        try (Response response = call.execute()) {
            return read(response, path);
        }
    }

    static OkHttpClient clientFor(String expectedHost, Dns resolver, CardSource.Cancellation cancellation) {
        return Client.BASE.newBuilder().dns(host -> {
            if (!expectedHost.equals(host) || cancellation.isCanceled() || !CardNetworkPolicy.allowed()) {
                throw rejectedAddress();
            }
            List<InetAddress> addresses = resolver.lookup(host);
            if (addresses == null || addresses.isEmpty() || addresses.size() > MAX_ADDRESSES) {
                throw rejectedAddress();
            }
            List<InetAddress> checked = new ArrayList<>(addresses);
            for (InetAddress address : checked) {
                if (!isPublic(address)) throw rejectedAddress();
            }
            if (cancellation.isCanceled() || !CardNetworkPolicy.allowed()) throw rejectedAddress();
            return checked;
        }).build();
    }

    static boolean acceptsDirectRoute(List<Proxy> routes) {
        if (routes == null || routes.isEmpty()) return false;
        for (Proxy route : routes) if (route == null || route.type() != Proxy.Type.DIRECT) return false;
        return true;
    }

    private static UnknownHostException rejectedAddress() {
        return new UnknownHostException("Card destination unavailable");
    }

    static boolean isPublic(InetAddress address) {
        if (address == null || address.isAnyLocalAddress() || address.isLoopbackAddress()
                || address.isLinkLocalAddress() || address.isSiteLocalAddress()
                || address.isMulticastAddress()) return false;
        byte[] ip = address.getAddress();
        int a = ip[0] & 255;
        int b = ip[1] & 255;
        int c = ip[2] & 255;
        if (ip.length == 4) {
            return !(a == 0 || a >= 224 || a == 100 && b >= 64 && b <= 127
                    || a == 192 && (b == 0 && (c == 0 || c == 2) || b == 88 && c == 99)
                    || a == 198 && (b == 18 || b == 19 || b == 51 && c == 100)
                    || a == 203 && b == 0 && c == 113);
        }
        if (ip.length != 16 || (a & 0xe0) != 0x20) return false;
        int d = ip[3] & 255;
        return !(a == 0x20 && (b == 0x01 && (c <= 0x01 || c == 0x0d && d == 0xb8) || b == 0x02)
                || a == 0x3f && b == 0xff && (c & 0xf0) == 0);
    }

    static String read(Response response, String path) throws IOException {
        if ("$status".equals(path)) return Integer.toString(response.code());
        ResponseBody body = response.body();
        String encoding = response.header("Content-Encoding");
        if (!response.isSuccessful() || body == null || body.contentLength() > MAX_BODY
                || encoding != null && !"identity".equalsIgnoreCase(encoding)) {
            throw new IOException("Card response unavailable");
        }
        try (InputStream input = body.byteStream()) {
            ByteArrayOutputStream data = new ByteArrayOutputStream();
            byte[] buffer = new byte[4096];
            for (int count; (count = input.read(buffer, 0, Math.min(buffer.length, MAX_BODY + 1 - data.size()))) != -1;) {
                if (data.size() + count > MAX_BODY) throw new IOException("Card response too large");
                data.write(buffer, 0, count);
            }
            String json = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(data.toByteArray())).toString();
            return CardData.scalar(json, path);
        }
    }

    private CardHttp() {}
}
