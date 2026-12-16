package com.example.myapplication.backup;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.jsoup.Connection;
import org.jsoup.Jsoup;

import java.io.IOException;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;

/**
 * 노션 로그인 (OAuth). 브라우저에서 허용을 누르면 앱으로 돌아오고, 받은 코드를 토큰으로 바꾼다.
 *
 * <p>노션의 일반 API는 로그인 마지막에 앱 비밀키를 요구해서 서버가 있어야 한다. MCP 서버는 비밀키 대신 PKCE를
 * 쓴다. 로그인마다 새로 만든 verifier를 앱만 알고 있으므로, 다른 앱이 코드를 가로채도 토큰으로 바꾸지 못한다.
 *
 * @see <a href="https://developers.notion.com/guides/mcp/build-mcp-client">노션 MCP 클라이언트 만들기</a>
 */
public final class NotionLogin {
    private NotionLogin() {
    }

    static final String MCP_URL = "https://mcp.notion.com/mcp";
    private static final String ISSUER = "https://mcp.notion.com";
    private static final String REGISTER_URL = ISSUER + "/register";
    private static final String AUTHORIZE_URL = ISSUER + "/authorize";
    private static final String TOKEN_URL = ISSUER + "/token";

    private static final String LOOPBACK = "http://127.0.0.1";
    private static final String CALLBACK_PATH = "/callback";
    /** 응답에 유효 시간이 없을 때만 쓴다. 짧게 잡으면 토큰을 조금 자주 바꿀 뿐이다. */
    private static final long DEFAULT_LIFETIME_SECONDS = 3600;

    /** 브라우저에 다녀오는 동안 기억할 것 */
    public record Pending(String clientId, String redirectUri, String verifier, String state) {
    }

    /** 브라우저가 돌려준 값. 노션이 보내지 않은 값은 null */
    public record Callback(String code, String state, String issuer, String error) {
    }

    /** @param expiresAt accessToken이 끝나는 시각 (ms) */
    public record Grant(String clientId, String accessToken, String refreshToken, long expiresAt) {
    }

    /**
     * 노션에 이 앱을 등록하고 앱 번호를 받는다. 번호는 비밀이 아니고, 한 번 받으면 계속 쓴다.
     *
     * <p>돌아올 주소는 포트 없이 등록한다. 127.0.0.1은 로그인할 때마다 포트가 달라도 같은 주소로 쳐 준다 (RFC 8252).
     */
    static String register() throws IOException {
        try {
            JSONObject body = new JSONObject()
                    .put("client_name", "SlimeNews")
                    .put("redirect_uris", new JSONArray().put(LOOPBACK + CALLBACK_PATH))
                    .put("grant_types", new JSONArray().put("authorization_code").put("refresh_token"))
                    .put("response_types", new JSONArray().put("code"))
                    .put("token_endpoint_auth_method", "none");
            return post(connect(REGISTER_URL)
                    .header("Content-Type", "application/json")
                    .requestBody(body.toString())).getString("client_id");
        } catch (JSONException e) {
            throw new IOException("노션 등록 응답을 읽지 못했어요", e);
        }
    }

    static Pending begin(String clientId, int port) {
        return new Pending(clientId, LOOPBACK + ":" + port + CALLBACK_PATH, randomText(), randomText());
    }

    /** 브라우저로 열 로그인 주소 */
    static String authorizeUrl(Pending pending) {
        return AUTHORIZE_URL + "?response_type=code"
                + "&client_id=" + encode(pending.clientId())
                + "&redirect_uri=" + encode(pending.redirectUri())
                + "&resource=" + encode(MCP_URL)
                + "&scope=default"
                + "&state=" + encode(pending.state())
                + "&code_challenge=" + challengeOf(pending.verifier())
                + "&code_challenge_method=S256"
                + "&prompt=consent";
    }

    /** 이 앱이 시작한 로그인에 대한 답인지. 같은 휴대폰의 다른 앱도 이 주소를 부를 수 있어서 꼭 확인한다. */
    public static boolean isReplyTo(Pending pending, Callback callback) {
        return pending.state().equals(callback.state()) && ISSUER.equals(callback.issuer());
    }

    /** "GET /callback?code=... HTTP/1.1"에서 로그인 결과를 꺼낸다. 다른 요청이면 null */
    public static Callback callbackOf(String requestLine) {
        String[] parts = requestLine.split(" ");
        if (parts.length != 3 || !parts[0].equals("GET") || !parts[1].startsWith(CALLBACK_PATH + "?")) {
            return null;
        }
        Map<String, String> values = new HashMap<>();
        try {
            for (String pair : parts[1].substring(CALLBACK_PATH.length() + 1).split("&")) {
                int eq = pair.indexOf('=');
                if (eq > 0) {
                    values.put(pair.substring(0, eq), URLDecoder.decode(pair.substring(eq + 1), "UTF-8"));
                }
            }
        } catch (java.io.UnsupportedEncodingException | IllegalArgumentException e) {
            return null;
        }
        return new Callback(values.get("code"), values.get("state"), values.get("iss"), values.get("error"));
    }

    static Grant exchange(Pending pending, String code) throws IOException {
        return grantOf(pending.clientId(), "", post(connect(TOKEN_URL)
                .data("grant_type", "authorization_code")
                .data("resource", MCP_URL)
                .data("code", code)
                .data("client_id", pending.clientId())
                .data("redirect_uri", pending.redirectUri())
                .data("code_verifier", pending.verifier())));
    }

    /**
     * 새 토큰을 받는다. 이때 refreshToken도 바뀌고 예전 것은 버려진다. 버려진 것을 나중에 다시 쓰면 노션이 도난으로
     * 보고 연결을 통째로 끊으므로, 결과를 바로 저장하고 동시에 두 번 부르지 않아야 한다.
     */
    static Grant refresh(Grant grant) throws IOException {
        return grantOf(grant.clientId(), grant.refreshToken(), post(connect(TOKEN_URL)
                .data("grant_type", "refresh_token")
                .data("resource", MCP_URL)
                .data("refresh_token", grant.refreshToken())
                .data("client_id", grant.clientId())));
    }

    private static Grant grantOf(String clientId, String oldRefreshToken, JSONObject json) throws IOException {
        try {
            long seconds = json.optLong("expires_in", DEFAULT_LIFETIME_SECONDS);
            return new Grant(clientId, json.getString("access_token"),
                    json.optString("refresh_token", oldRefreshToken),
                    System.currentTimeMillis() + seconds * 1000);
        } catch (JSONException e) {
            throw new IOException("노션 로그인 응답에 토큰이 없어요", e);
        }
    }

    private static Connection connect(String url) {
        return Jsoup.connect(url)
                .method(Connection.Method.POST)
                .header("Accept", "application/json")
                .timeout(30_000)
                .followRedirects(false) // 토큰이 다른 주소로 새지 않게
                .ignoreContentType(true)
                .ignoreHttpErrors(true);
    }

    /** 오류 메시지에 응답 내용을 넣지 않는다. 토큰이 로그에 남을 수 있다. */
    private static JSONObject post(Connection connection) throws IOException {
        Connection.Response res = connection.execute();
        JSONObject json;
        try {
            json = new JSONObject(res.body());
        } catch (JSONException e) {
            throw new IOException("노션 로그인 오류 " + res.statusCode());
        }
        if (res.statusCode() >= 200 && res.statusCode() < 300) {
            return json;
        }
        String error = json.optString("error");
        if (error.equals("invalid_grant") || error.equals("invalid_client")) {
            throw new NotionSync.SetupException("로그인이 풀렸어요. 설정에서 다시 연결해 주세요.");
        }
        throw new IOException("노션 로그인 오류 " + res.statusCode() + " " + error);
    }

    // PKCE

    private static String randomText() {
        byte[] bytes = new byte[32];
        new SecureRandom().nextBytes(bytes);
        return base64Url(bytes);
    }

    /** 로그인 주소에는 verifier 대신 이 해시를 보낸다. */
    public static String challengeOf(String verifier) {
        try {
            return base64Url(MessageDigest.getInstance("SHA-256")
                    .digest(verifier.getBytes(StandardCharsets.US_ASCII)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e); // SHA-256은 모든 기기에 있다
        }
    }

    private static String base64Url(byte[] bytes) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static String encode(String s) {
        try {
            return URLEncoder.encode(s, "UTF-8"); // Charset을 받는 메서드는 안드로이드 13부터 있다
        } catch (java.io.UnsupportedEncodingException e) {
            throw new IllegalStateException(e);
        }
    }
}
