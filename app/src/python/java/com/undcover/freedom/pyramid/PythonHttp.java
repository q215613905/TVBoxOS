package com.undcover.freedom.pyramid;

import android.util.Base64;

import org.json.JSONArray;
import org.json.JSONObject;

import java.net.ConnectException;
import java.net.Proxy;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.util.Iterator;
import java.util.concurrent.TimeUnit;

import javax.net.ssl.SSLHandshakeException;
import javax.net.ssl.SSLPeerUnverifiedException;

import okhttp3.Headers;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import okhttp3.ResponseBody;

/**
 * Uses the app's configured OkHttp stack for Python sites which reject the
 * embedded Python requests TLS/network fingerprint.
 */
public final class PythonHttp {

    private static final MediaType JSON = MediaType.parse("application/json; charset=utf-8");

    private PythonHttp() {
    }

    private static class PreparedClient {
        static final OkHttpClient INSTANCE = new OkHttpClient.Builder()
                .proxy(Proxy.NO_PROXY)
                .followRedirects(false)
                .retryOnConnectionFailure(false)
                .build();
    }

    public static String requestPrepared(String method, String url, String headersJson, String body,
                                         int connectTimeoutMs, int readTimeoutMs) {
        return request(method, url, headersJson, body, true, false, connectTimeoutMs, readTimeoutMs);
    }

    public static String request(String method, String url, String headersJson, String body, boolean followRedirects) {
        return request(method, url, headersJson, body, false, followRedirects, 0, 0);
    }

    private static String request(String method, String url, String headersJson, String body,
                                  boolean prepared, boolean followRedirects, int connectTimeoutMs, int readTimeoutMs) {
        JSONObject result = new JSONObject();
        try {
            Request.Builder builder = new Request.Builder().url(url);
            if (headersJson != null && !headersJson.isEmpty()) {
                JSONObject headers = new JSONObject(headersJson);
                Iterator<String> keys = headers.keys();
                while (keys.hasNext()) {
                    String key = keys.next();
                    builder.header(key, headers.optString(key));
                }
            }

            RequestBody requestBody = null;
            if (!"GET".equalsIgnoreCase(method) && !"HEAD".equalsIgnoreCase(method)) {
                // Keep the supplied Content-Type for a byte body, including gzip or signed JSON.
                requestBody = prepared
                        ? RequestBody.create(null, Base64.decode(body, Base64.DEFAULT))
                        : RequestBody.create(JSON, body == null ? "" : body);
            }
            Request request = builder.method(method, requestBody).build();
            OkHttpClient client;
            if (prepared) {
                client = PreparedClient.INSTANCE.newBuilder()
                        .connectTimeout(connectTimeoutMs, TimeUnit.MILLISECONDS)
                        .readTimeout(readTimeoutMs, TimeUnit.MILLISECONDS)
                        .build();
            } else {
                client = com.github.catvod.net.OkHttp.client();
                if (!followRedirects) {
                    client = client.newBuilder().followRedirects(false).followSslRedirects(false).build();
                }
            }
            try (Response response = client.newCall(request).execute()) {
                result.put("status_code", response.code());
                ResponseBody responseBody = response.body();
                if (prepared) {
                    Headers headers = response.headers();
                    JSONArray responseHeaders = new JSONArray();
                    for (int i = 0; i < headers.size(); i++) {
                        responseHeaders.put(new JSONArray().put(headers.name(i)).put(headers.value(i)));
                    }
                    result.put("headers", responseHeaders);
                    result.put("reason", response.message());
                    result.put("content", responseBody == null ? "" : Base64.encodeToString(responseBody.bytes(), Base64.NO_WRAP));
                } else {
                    JSONObject responseHeaders = new JSONObject();
                    for (String name : response.headers().names()) {
                        responseHeaders.put(name, response.header(name));
                    }
                    result.put("headers", responseHeaders);
                    result.put("text", responseBody == null ? "" : responseBody.string());
                }
            }
        } catch (Throwable error) {
            result = new JSONObject();
            try {
                result.put("error", error.toString());
                if (prepared && (error instanceof ConnectException || error instanceof UnknownHostException
                        || error instanceof SSLHandshakeException || error instanceof SSLPeerUnverifiedException)) {
                    result.put("connect_error", true);
                } else if (prepared && error instanceof SocketTimeoutException) {
                    result.put("timeout", true);
                }
            } catch (Exception ignored) {
            }
        }
        return result.toString();
    }
}
