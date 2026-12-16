package com.example.myapplication.backup;

import com.example.myapplication.util.Texts;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.jsoup.Connection;
import org.jsoup.Jsoup;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.util.Iterator;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 노션 공식 API로 페이지를 만들고 읽고 고친다. 백그라운드 스레드에서만 쓴다.
 *
 * @see <a href="https://developers.notion.com/guides/data-apis/working-with-markdown-content">마크다운으로 다루기</a>
 */
public final class NotionClient implements NotionSync.Api {

    private static final String API = "https://api.notion.com";
    private static final String VERSION = "2026-12-01";
    /** 무료 요금제 한도: 1분에 180번 */
    private static final long INTERVAL_MS = 350;
    private static final int MAX_WAIT_SECONDS = 60;

    /** 토큰·권한 문제처럼 사용자가 고쳐야 하는 오류 (메시지를 그대로 보여 준다) */
    public static final class SetupException extends IOException {
        public SetupException(String message) {
            super(message);
        }
    }

    private final String api;
    private final String token;
    private final String parentId;
    private long lastRequest = 0;

    public NotionClient(String token, String parentId) {
        this(API, token, parentId);
    }

    /** api: 테스트용 가짜 서버 주소 */
    NotionClient(String api, String token, String parentId) {
        this.api = api;
        this.token = token;
        this.parentId = parentId;
    }

    private static final Pattern PEEK = Pattern.compile("[?&]p=([0-9a-fA-F]{32})(?:&|$)");
    private static final Pattern LAST_ID = Pattern.compile("([0-9a-fA-F]{32})$");

    /** 노션 '링크 복사' 주소에서 페이지 id (32자). 찾지 못하면 null */
    public static String pageIdOf(String link) {
        if (Texts.isBlank(link)) return null;
        String s = link.trim();
        Matcher peek = PEEK.matcher(s); // 데이터베이스 안에서 옆으로 연 페이지
        if (peek.find()) return peek.group(1).toLowerCase(Locale.ROOT);
        int cut = s.indexOf('#');
        if (cut >= 0) s = s.substring(0, cut);
        cut = s.indexOf('?');
        if (cut >= 0) s = s.substring(0, cut);
        while (s.endsWith("/")) s = s.substring(0, s.length() - 1);
        s = s.substring(s.lastIndexOf('/') + 1).replace("-", "");
        Matcher m = LAST_ID.matcher(s);
        return m.find() ? m.group(1).toLowerCase(Locale.ROOT) : null;
    }

    /** 연결 확인: 백업할 페이지의 제목 */
    public String parentTitle() throws IOException {
        try {
            JSONObject properties = request(Connection.Method.GET, "/v1/pages/" + parentId, null).optJSONObject("properties");
            if (properties != null) {
                for (Iterator<String> it = properties.keys(); it.hasNext(); ) {
                    JSONObject p = properties.optJSONObject(it.next());
                    JSONArray title = p == null ? null : p.optJSONArray("title");
                    if (title == null) continue;
                    StringBuilder out = new StringBuilder();
                    for (int i = 0; i < title.length(); i++) out.append(title.getJSONObject(i).optString("plain_text"));
                    if (!Texts.isBlank(out.toString())) return out.toString();
                }
            }
            return "제목 없는 페이지";
        } catch (FileNotFoundException | NotionSync.ItemException e) {
            throw noParent();
        } catch (JSONException e) {
            throw new IOException(e);
        }
    }

    @Override
    public String create(String title, String markdown) throws IOException {
        try {
            JSONObject text = new JSONObject().put("text", new JSONObject().put("content", Texts.take(title, 1900)));
            JSONObject body = new JSONObject()
                    .put("parent", new JSONObject().put("page_id", parentId))
                    .put("properties", new JSONObject()
                            .put("title", new JSONObject().put("title", new JSONArray().put(text))))
                    .put("markdown_version", "v2")
                    .put("markdown", markdown);
            return request(Connection.Method.POST, "/v1/pages", body).getString("id");
        } catch (FileNotFoundException e) {
            throw noParent();
        } catch (JSONException e) {
            throw new IOException(e);
        }
    }

    @Override
    public String read(String pageId) throws IOException {
        return markdownOf(request(Connection.Method.GET, "/v1/pages/" + pageId + "/markdown?markdown_version=v2", null));
    }

    @Override
    public String replace(String pageId, String markdown) throws IOException {
        return patch(pageId, "replace_content", "new_str", markdown);
    }

    @Override
    public String append(String pageId, String markdown) throws IOException {
        return patch(pageId, "insert_content", "content", markdown); // 위치를 안 적으면 페이지 끝
    }

    private String patch(String pageId, String type, String field, String markdown) throws IOException {
        try {
            JSONObject body = new JSONObject()
                    .put("markdown_version", "v2")
                    .put("type", type)
                    .put(type, new JSONObject().put(field, markdown));
            return markdownOf(request(Connection.Method.PATCH, "/v1/pages/" + pageId + "/markdown", body));
        } catch (JSONException e) {
            throw new IOException(e);
        }
    }

    private static String markdownOf(JSONObject page) {
        return page.optString("markdown");
    }

    private static SetupException noParent() {
        return new SetupException("노션 페이지를 찾을 수 없어요. 페이지 링크와 토큰의 권한을 확인해 주세요.");
    }

    /** @param path 주소에 기사 내용은 넣지 않는다 (내용은 항상 body로) */
    private JSONObject request(Connection.Method method, String path, JSONObject body) throws IOException {
        for (int attempt = 0; ; attempt++) {
            pause(lastRequest + INTERVAL_MS - System.currentTimeMillis());
            lastRequest = System.currentTimeMillis();

            Connection c = Jsoup.connect(api + path)
                    .method(method)
                    .header("Authorization", "Bearer " + token)
                    .header("Notion-Version", VERSION)
                    .timeout(30_000)
                    .followRedirects(false) // 토큰이 다른 주소로 새지 않게
                    .ignoreContentType(true)
                    .ignoreHttpErrors(true)
                    .maxBodySize(0);
            if (body != null) c.header("Content-Type", "application/json").requestBody(body.toString());
            Connection.Response res = c.execute();
            int status = res.statusCode();
            if (status == 429 && attempt < 2) {
                pause(retryAfter(res.header("Retry-After")) * 1000L);
                continue;
            }
            if (status >= 200 && status < 300) {
                try {
                    return new JSONObject(res.body());
                } catch (JSONException e) {
                    throw new IOException("노션 응답을 읽지 못했어요", e);
                }
            }
            if (status == 401) throw new SetupException("노션 토큰이 만료됐거나 잘못됐어요. 새 토큰으로 다시 연결해 주세요.");
            if (status == 403) throw new SetupException("노션 토큰에 쓰기 권한이 없어요. 토큰 권한(Notion API)을 확인해 주세요.");
            if (status == 404) throw new FileNotFoundException("노션 페이지 없음");
            if (status == 400) throw new NotionSync.ItemException("노션이 내용을 받지 않았어요");
            throw new IOException("노션 오류 " + status);
        }
    }

    private static int retryAfter(String header) {
        try {
            return Math.max(1, Math.min(MAX_WAIT_SECONDS, Integer.parseInt(header)));
        } catch (NumberFormatException e) {
            return 5;
        }
    }

    private static void pause(long ms) throws IOException {
        if (ms <= 0) return;
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new java.io.InterruptedIOException();
        }
    }
}
