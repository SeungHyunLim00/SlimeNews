package com.example.myapplication.backup;

import com.example.myapplication.util.Texts;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.jsoup.Connection;
import org.jsoup.Jsoup;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.util.Locale;

/**
 * 노션 MCP 서버로 페이지를 만들고 읽고 고친다. 백그라운드 스레드에서만 쓴다.
 *
 * <p>MCP는 원래 AI가 쓰는 통로지만 여기서는 정해진 도구 이름과 값을 앱이 직접 보낸다. 기사 내용이 AI로 가지는
 * 않는다.
 *
 * @see <a href="https://developers.notion.com/guides/mcp/tools-pages-reference">페이지 도구 설명</a>
 */
final class NotionClient implements NotionSync.Api {

    private static final String PROTOCOL = "2026-07-28";
    /** 무료 요금제 한도: 1분에 180번 */
    private static final long INTERVAL_MS = 350;
    private static final int MAX_RATE_LIMIT_RETRIES = 2;
    private static final int MAX_WAIT_SECONDS = 60;
    private static final int MAX_TASK_POLLS = 30;
    private static final int TITLE_LIMIT = 1900;

    private final NotionSession session;
    /** 기사 페이지들을 담을 페이지. 아직 없으면 null */
    private final String parentId;
    private long lastRequest = 0;

    NotionClient(NotionSession session, String parentId) {
        this.session = session;
        this.parentId = parentId;
    }

    /** 기사 페이지들을 담을 페이지를 새로 만든다. 부모를 적지 않으면 나만 보는 페이지가 된다. */
    String createParent(String title) throws IOException {
        return createPage(null, title, "SlimeNews에서 칠한 문장이 기사마다 한 페이지씩 여기에 저장돼요.");
    }

    @Override
    public String create(String title, String markdown) throws IOException {
        try {
            return createPage(parentId, title, markdown);
        } catch (FileNotFoundException e) {
            throw new NotionSync.SetupException("백업하던 페이지를 찾을 수 없어요. 설정에서 다시 연결해 주세요.");
        }
    }

    private String createPage(String parent, String title, String markdown) throws IOException {
        try {
            JSONObject page = new JSONObject()
                    .put("properties", new JSONObject().put("title", Texts.take(title, TITLE_LIMIT)))
                    .put("content", markdown);
            JSONObject arguments = new JSONObject()
                    .put("pages", new JSONArray().put(page))
                    .put("allow_async", false); // 페이지 id를 바로 받아야 같은 기사를 두 번 만들지 않는다
            if (parent != null) {
                arguments.put("parent", new JSONObject().put("page_id", parent));
            }
            return callTool("notion-create-pages", arguments).getJSONArray("pages").getJSONObject(0).getString("id");
        } catch (JSONException e) {
            throw new IOException("노션이 새 페이지의 id를 알려 주지 않았어요", e);
        }
    }

    @Override
    public String read(String pageId) throws IOException {
        try {
            JSONObject page = callTool("notion-fetch", new JSONObject().put("id", pageId));
            return NotionText.contentOf(page.getString("text"));
        } catch (JSONException e) {
            throw new IOException("노션 페이지를 읽지 못했어요", e);
        }
    }

    @Override
    public String replace(String pageId, String markdown) throws IOException {
        try {
            update(new JSONObject()
                    .put("page_id", pageId)
                    .put("command", "replace_content")
                    .put("new_str", markdown));
        } catch (JSONException e) {
            throw new IOException(e);
        }
        return read(pageId);
    }

    /** 사용자가 고친 페이지에 쓴다. 마지막 부분만 '그 부분 + 새 문장'으로 바꿔서 나머지는 건드리지 않는다. */
    @Override
    public String append(String pageId, String markdown) throws IOException {
        String tail = NotionText.uniqueTail(read(pageId));
        if (tail.isEmpty()) {
            return replace(pageId, markdown);
        }
        try {
            update(new JSONObject()
                    .put("page_id", pageId)
                    .put("command", "update_content")
                    .put("content_updates", new JSONArray().put(new JSONObject()
                            .put("old_str", tail)
                            .put("new_str", tail + "\n" + markdown))));
        } catch (JSONException e) {
            throw new IOException(e);
        }
        return read(pageId);
    }

    /** 오래 걸리면 노션이 결과 대신 작업 번호를 준다. 그때는 끝날 때까지 기다린다. */
    private void update(JSONObject arguments) throws IOException, JSONException {
        JSONObject task = taskOf(callTool("notion-update-page", arguments.put("allow_async", false)));
        for (int i = 0; task != null && i < MAX_TASK_POLLS; i++) {
            String status = task.optString("status");
            if (status.equals("succeeded")) {
                return;
            }
            if (status.equals("failed")) {
                throw new NotionSync.ItemException("노션이 페이지를 고치지 못했어요");
            }
            pause(seconds(task.optInt("poll_after_seconds", 2)) * 1000L);
            JSONObject answer = callTool("notion-get-async-task",
                    new JSONObject().put("task_id", task.getString("id")));
            JSONObject next = taskOf(answer);
            task = next != null ? next : answer.put("id", task.getString("id"));
        }
        if (task != null) {
            throw new IOException("노션 작업이 너무 오래 걸려요");
        }
    }

    private static JSONObject taskOf(JSONObject answer) {
        JSONObject nested = answer.optJSONObject("async_task");
        if (nested != null) {
            return nested;
        }
        return answer.optString("object").equals("async_task") ? answer : null;
    }

    // 통신 (JSON-RPC)

    /** @return 도구가 돌려준 JSON. JSON이 아니면 "text"에 글을 그대로 담는다 */
    private JSONObject callTool(String tool, JSONObject arguments) throws IOException, JSONException {
        boolean refreshed = false;
        int rateLimited = 0;
        while (true) {
            Connection.Response res = send(tool, arguments);
            int status = res.statusCode();
            if (status == 401 && !refreshed) {
                session.refresh();
                refreshed = true;
                continue;
            }
            if (status == 429 && rateLimited < MAX_RATE_LIMIT_RETRIES) {
                rateLimited++;
                pause(retryAfter(res.header("Retry-After")) * 1000L);
                continue;
            }
            if (status == 401) {
                throw new NotionSync.SetupException("로그인이 풀렸어요. 설정에서 다시 연결해 주세요.");
            }
            if (status == 403) {
                throw new NotionSync.SetupException("이 워크스페이스에서 SlimeNews를 쓸 수 없어요. 관리자 설정을 확인해 주세요.");
            }
            if (status < 200 || status >= 300) {
                throw new IOException("노션 오류 " + status);
            }

            JSONObject result = resultOf(res);
            String text = textOf(result);
            if (!result.optBoolean("isError")) {
                return jsonOr(text);
            }
            JSONObject error = errorOf(result, text);
            String code = error.optString("code").toLowerCase(Locale.ROOT);
            if (code.equals("rate_limited")) {
                if (rateLimited >= MAX_RATE_LIMIT_RETRIES) {
                    throw new IOException("노션 요청 한도를 넘었어요");
                }
                rateLimited++;
                pause(seconds(error.optInt("retry_after_seconds", 5)) * 1000L);
                continue;
            }
            throw toException(code, text);
        }
    }

    /** 기사 하나의 문제인지, 노션이 잠깐 안 되는 것인지 나눈다. 앞의 것은 그 기사만 건너뛴다. */
    private static IOException toException(String code, String text) {
        if (code.equals("object_not_found") || text.contains("object_not_found")) {
            return new FileNotFoundException("노션 페이지 없음");
        }
        if (code.startsWith("internal") || code.contains("unavailable") || code.contains("timeout")) {
            return new IOException("노션 오류 " + code);
        }
        return new NotionSync.ItemException("노션이 내용을 받지 않았어요");
    }

    private Connection.Response send(String tool, JSONObject arguments) throws IOException, JSONException {
        pause(lastRequest + INTERVAL_MS - System.currentTimeMillis());
        String token = session.accessToken();
        lastRequest = System.currentTimeMillis();

        JSONObject meta = new JSONObject()
                .put("io.modelcontextprotocol/protocolVersion", PROTOCOL)
                .put("io.modelcontextprotocol/clientCapabilities", new JSONObject())
                .put("io.modelcontextprotocol/clientInfo",
                        new JSONObject().put("name", "SlimeNews").put("version", "1.0"));
        JSONObject body = new JSONObject()
                .put("jsonrpc", "2.0")
                .put("id", 1)
                .put("method", "tools/call")
                .put("params", new JSONObject()
                        .put("_meta", meta)
                        .put("name", tool)
                        .put("arguments", arguments));
        return Jsoup.connect(NotionLogin.MCP_URL)
                .method(Connection.Method.POST)
                .header("Authorization", "Bearer " + token)
                .header("Content-Type", "application/json")
                .header("Accept", "application/json, text/event-stream")
                .header("MCP-Protocol-Version", PROTOCOL)
                .header("Mcp-Method", "tools/call")
                .header("Mcp-Name", tool)
                .requestBody(body.toString())
                .timeout(60_000)
                .followRedirects(false) // 토큰이 다른 주소로 새지 않게
                .ignoreContentType(true)
                .ignoreHttpErrors(true)
                .maxBodySize(0)
                .execute();
    }

    /** 응답은 JSON 하나일 때도 있고 이벤트 스트림일 때도 있다. 스트림에는 진행 알림이 섞여 올 수 있다. */
    private static JSONObject resultOf(Connection.Response res) throws IOException, JSONException {
        String type = res.contentType();
        JSONObject answer = null;
        if (type != null && type.startsWith("text/event-stream")) {
            for (String data : NotionText.eventData(res.body())) {
                JSONObject event = new JSONObject(data);
                if (event.has("result") || event.has("error")) {
                    answer = event;
                }
            }
        } else {
            answer = new JSONObject(res.body());
        }
        if (answer == null) {
            throw new IOException("노션 응답이 비어 있어요");
        }
        JSONObject error = answer.optJSONObject("error");
        if (error != null) {
            throw new IOException("노션 MCP 오류 " + error.optInt("code"));
        }
        return answer.getJSONObject("result");
    }

    private static String textOf(JSONObject result) {
        JSONArray content = result.optJSONArray("content");
        for (int i = 0; content != null && i < content.length(); i++) {
            JSONObject block = content.optJSONObject(i);
            if (block != null && block.optString("type").equals("text")) {
                return block.optString("text");
            }
        }
        return "";
    }

    private static JSONObject jsonOr(String text) throws JSONException {
        try {
            return new JSONObject(text);
        } catch (JSONException e) {
            return new JSONObject().put("text", text);
        }
    }

    private static JSONObject errorOf(JSONObject result, String text) throws JSONException {
        JSONObject body = result.optJSONObject("structuredContent");
        if (body == null) {
            body = jsonOr(text);
        }
        JSONObject error = body.optJSONObject("error");
        return error != null ? error : body;
    }

    private static int retryAfter(String header) {
        try {
            return seconds(Integer.parseInt(header));
        } catch (NumberFormatException e) {
            return 5;
        }
    }

    private static int seconds(int value) {
        return Math.max(1, Math.min(MAX_WAIT_SECONDS, value));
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
