package com.hana.zdte;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Map;

/** Minimal HTTP helper. Returns the body, or null on any failure. */
public class HttpUtil {

    /** Test-only body overrides: when a URL is present here the body is
     * returned without any network call. Empty in production. */
    public static final java.util.Map<String, String> testBodies =
            new java.util.HashMap<String, String>();

    /** HTTP result with the status code (for 401 handling). */
    public static class Resp {
        public int code;
        public String body;
        public Resp(int code, String body) {
            this.code = code;
            this.body = body;
        }
    }

    public static String get(String urlStr, Map<String, String> headers) {
        Resp r = request("GET", urlStr, null, headers);
        return r == null ? null : r.body;
    }

    /** GET that also reports the status code (null body on network failure). */
    public static Resp getResp(String urlStr, Map<String, String> headers) {
        return request("GET", urlStr, null, headers);
    }

    /** POST with a JSON body. Test bodies are keyed "POST:<url>". */
    public static Resp postJson(String urlStr, String jsonBody,
                                Map<String, String> headers) {
        return request("POST", urlStr, jsonBody, headers);
    }

    private static Resp request(String method, String urlStr, String jsonBody,
                                Map<String, String> headers) {
        String testKey = "POST".equals(method) ? "POST:" + urlStr : urlStr;
        String test = testBodies.get(testKey);
        if (test != null) return new Resp(200, test);
        HttpURLConnection c = null;
        try {
            URL url = new URL(urlStr);
            c = (HttpURLConnection) url.openConnection();
            c.setRequestMethod(method);
            c.setConnectTimeout(15000);
            c.setReadTimeout(20000);
            c.setInstanceFollowRedirects(true);
            c.setRequestProperty("User-Agent",
                    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
                    + "(KHTML, like Gecko) Chrome/120.0 Safari/537.36");
            if (headers != null) {
                for (Map.Entry<String, String> e : headers.entrySet()) {
                    c.setRequestProperty(e.getKey(), e.getValue());
                }
            }
            if (jsonBody != null) {
                c.setDoOutput(true);
                c.setRequestProperty("Content-Type", "application/json");
                byte[] bytes = jsonBody.getBytes("UTF-8");
                c.setRequestProperty("Content-Length", Integer.toString(bytes.length));
                c.getOutputStream().write(bytes);
            }
            int code = c.getResponseCode();
            InputStream in = (code >= 200 && code < 300)
                    ? c.getInputStream() : c.getErrorStream();
            if (in == null) return new Resp(code, null);
            BufferedReader r = new BufferedReader(new InputStreamReader(in, "UTF-8"));
            StringBuilder sb = new StringBuilder();
            char[] buf = new char[8192];
            int n;
            while ((n = r.read(buf)) != -1) sb.append(buf, 0, n);
            r.close();
            if (code < 200 || code >= 300) return new Resp(code, null);
            return new Resp(code, sb.toString());
        } catch (Exception e) {
            return null;
        } finally {
            if (c != null) c.disconnect();
        }
    }

    /** Parses "$1,234.56", "0.04", "--" or null into a Double, or null. */
    public static Double money(String s) {
        if (s == null) return null;
        s = s.trim().replace("$", "").replace(",", "").replace("%", "");
        if (s.isEmpty() || s.equals("--")) return null;
        try {
            return Double.parseDouble(s);
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
