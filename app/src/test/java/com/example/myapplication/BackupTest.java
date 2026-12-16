package com.example.myapplication;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.example.myapplication.backup.BackupFile;
import com.example.myapplication.backup.BackupItem;
import com.example.myapplication.backup.NotionLogin;
import com.example.myapplication.backup.NotionSync;
import com.example.myapplication.backup.NotionText;

import org.junit.Test;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

/** 백업: 파일·노션에 새 기사는 추가하고 바뀐 기사만 고친다. 사용자가 고친 것은 덮어쓰지 않는다 */
public class BackupTest {

    /** 하이라이트 id 들로 만든 기사 */
    private static BackupItem item(String key, long... ids) {
        Map<Long, String> quotes = new LinkedHashMap<>();
        StringBuilder body = new StringBuilder("- 가상일보\n");
        for (long id : ids) {
            quotes.put(id, "> 문장" + id + "\n");
            body.append("\n> 문장").append(id).append('\n');
        }
        return new BackupItem(key, "제목 " + key, "## 제목 " + key + "\n\n", body.toString(), quotes);
    }

    private static String merge(String existing, String header, BackupItem... items) {
        return BackupFile.merge(existing, header, Arrays.asList(items)).text();
    }

    // ───────────── 파일 ─────────────

    @Test
    public void writesNewFileAndIsStable() {
        String first = merge("", "# 보관함\n", item("b", 2), item("a", 1));
        assertTrue(first.indexOf("# 보관함") < first.indexOf("제목 b"));
        assertTrue(first.indexOf("제목 b") < first.indexOf("제목 a"));
        BackupFile.Result again = BackupFile.merge(first, "# 보관함\n", Arrays.asList(item("b", 2), item("a", 1)));
        assertEquals(first, again.text());
        assertEquals(0, again.added() + again.updated());
    }

    @Test
    public void addsNewArticlesOnTopAndKeepsDeletedOnes() {
        String text = merge(merge("", "# v1\n", item("a", 1)), "# v2\n", item("b", 2)); // a 는 앱에서 지워졌다
        assertFalse(text.contains("# v1"));
        assertTrue(text.indexOf("# v2") < text.indexOf("제목 b"));
        assertTrue(text.indexOf("제목 b") < text.indexOf("제목 a"));
    }

    @Test
    public void updatesOnlyChangedArticleAndKeepsNotesOutside() {
        String text = merge("", "# h\n", item("a", 1), item("b", 2)) + "\n내 메모\n";
        String next = merge(text, "# h\n", item("a", 1, 3), item("b", 2));
        assertTrue(next.contains("> 문장1\n\n> 문장3\n"));
        assertTrue(next.endsWith("\n내 메모\n"));
        assertEquals(next.indexOf("## 제목 a"), next.lastIndexOf("## 제목 a"));
    }

    @Test
    public void userEditedArticleOnlyGetsNewQuotes() {
        String edited = merge("", "# h\n", item("a", 1, 2)).replace("> 문장1\n", "> 문장1 (내 생각)\n").replace("\n> 문장2\n", "");
        String next = merge(edited, "# h\n", item("a", 1, 2, 3));
        assertTrue(next.contains("문장1 (내 생각)"));
        assertFalse(next.contains("문장2")); // 사용자가 지운 문장은 되살리지 않는다
        assertTrue(next.contains("> 문장3\n"));
        // 그다음 백업에서도 계속 지켜진다
        String third = merge(next, "# h\n", item("a", 1, 2, 3, 4));
        assertTrue(third.contains("문장1 (내 생각)"));
        assertEquals(third.indexOf("문장3"), third.lastIndexOf("문장3"));
        assertTrue(third.contains("문장4"));
    }

    @Test
    public void survivesBrokenMarksAndWindowsLineEndings() {
        String text = merge("", "# h\n", item("a", 1));
        assertEquals(text, merge(text.replace("\n", "\r\n"), "# h\n", item("a", 1)));
        // 끝 주석이 지워졌으면 그 기사는 건드리지 않는다
        String broken = text.replace("<!-- /slimenews:a -->\n", "");
        assertEquals(broken, merge(broken, "# h\n", item("a", 1, 2)));
        // 머리말이 지워졌으면 다시 만든다
        assertTrue(merge("내 메모\n", "# h\n", item("a", 1)).endsWith("\n내 메모\n"));
    }

    // ───────────── 노션 ─────────────

    private static final class FakeNotion implements NotionSync.Api, NotionSync.States {
        final Map<String, String> pages = new LinkedHashMap<>();
        final Map<String, String> states = new HashMap<>();
        int calls = 0;
        boolean readFails = false;

        public String create(String title, String markdown) throws IOException {
            calls++;
            if (title.contains("bad")) throw new NotionSync.ItemException("400");
            String id = "p" + (pages.size() + 1);
            pages.put(id, markdown);
            return id;
        }

        public String read(String id) throws IOException {
            calls++;
            if (readFails) throw new IOException("offline");
            if (!pages.containsKey(id)) throw new FileNotFoundException(id);
            return pages.get(id).trim(); // 노션은 보낸 글과 조금 다르게 돌려줄 수 있다
        }

        public String replace(String id, String markdown) throws IOException {
            pages.put(id, markdown);
            return read(id);
        }

        public String append(String id, String markdown) throws IOException {
            pages.put(id, pages.get(id) + markdown);
            return read(id);
        }

        public NotionSync.State get(String key) {
            return NotionSync.State.decode(states.get(key));
        }

        public void put(String key, NotionSync.State s) {
            states.put(key, s.encode());
        }

        NotionSync.Result sync(BackupItem... items) throws IOException {
            return NotionSync.sync(Arrays.asList(items), this, this);
        }
    }

    @Test
    public void notionCreatesOnceThenReplacesChangedPage() throws Exception {
        FakeNotion n = new FakeNotion();
        assertEquals(new NotionSync.Result(2, 0, 0), n.sync(item("a", 1), item("b", 2)));
        int calls = n.calls;
        assertEquals(new NotionSync.Result(0, 0, 0), n.sync(item("a", 1), item("b", 2)));
        assertEquals(calls, n.calls); // 바뀐 것이 없으면 요청도 없다
        assertEquals(new NotionSync.Result(0, 1, 0), n.sync(item("a", 1, 3), item("b", 2)));
        assertEquals(item("a", 1, 3).body(), n.pages.get("p1"));
        assertEquals(2, n.pages.size());
    }

    @Test
    public void notionKeepsUserEdits() throws Exception {
        FakeNotion n = new FakeNotion();
        n.sync(item("a", 1));
        n.pages.put("p1", "내가 정리한 글");
        n.sync(item("a", 1, 2));
        assertEquals("내가 정리한 글\n> 문장2\n", n.pages.get("p1"));
        n.sync(item("a", 1, 2, 3));
        assertEquals("내가 정리한 글\n> 문장2\n\n> 문장3\n", n.pages.get("p1"));
    }

    @Test
    public void notionRecreatesMissingPageAndSkipsBadItem() throws Exception {
        FakeNotion n = new FakeNotion();
        assertEquals(new NotionSync.Result(1, 0, 1), n.sync(item("bad", 1), item("a", 1)));
        n.pages.clear();
        assertEquals(new NotionSync.Result(1, 0, 0), n.sync(item("a", 1, 2)));
    }

    @Test
    public void notionDoesNotDuplicateWhenConnectionDropsAfterCreate() throws Exception {
        FakeNotion n = new FakeNotion();
        n.readFails = true;
        try {
            n.sync(item("a", 1));
        } catch (IOException expected) {
            assertEquals("offline", expected.getMessage());
        }
        n.readFails = false;
        n.sync(item("a", 1));
        n.sync(item("a", 1, 2));
        assertEquals(1, n.pages.size());
        assertTrue(n.pages.get("p1").contains("문장2"));
    }

    @Test
    public void stateSurvivesEncoding() {
        NotionSync.State s = new NotionSync.State("p", "a", "", Collections.singleton(7L));
        assertEquals(s, NotionSync.State.decode(s.encode()));
        assertNull(NotionSync.State.decode("broken"));
        assertNull(NotionSync.State.decode(null));
    }

    @Test
    public void readsOnlyPageContent() {
        assertEquals("> 문장1\n내 메모", NotionText.contentOf(
                "<page url=\"x\">\n<properties>\n{}\n</properties>\n<content>\n> 문장1\n내 메모\n</content>\n</page>"));
        assertEquals("표시 없는 글", NotionText.contentOf(" 표시 없는 글\n"));
    }

    @Test
    public void findsTailThatAppearsOnce() {
        assertEquals("> 문장2", NotionText.uniqueTail("> 문장1\n\n> 문장2\n"));
        // 마지막 줄이 위에도 있으면 하나뿐일 때까지 앞줄을 더한다
        assertEquals("나\n같은 줄", NotionText.uniqueTail("가\n같은 줄\n나\n같은 줄"));
        assertEquals("> 문장12\n> 문장1", NotionText.uniqueTail("> 문장12\n> 문장1"));
        assertEquals("", NotionText.uniqueTail("\n"));
    }

    @Test
    public void readsEventStream() {
        assertEquals(Arrays.asList("{\"a\":1}", "{\"b\":\n2}"), NotionText.eventData(
                ": ping\n\nevent: message\ndata: {\"a\":1}\n\ndata: {\"b\":\r\ndata: 2}\r\n"));
    }

    @Test
    public void loginChallengeMatchesStandardExample() { // RFC 7636 부록 B
        assertEquals("E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM",
                NotionLogin.challengeOf("dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk"));
    }

    @Test
    public void readsLoginReplyFromRequestLine() {
        assertEquals(new NotionLogin.Callback("a b", "s", "https://mcp.notion.com", null), NotionLogin.callbackOf(
                "GET /callback?code=a%20b&state=s&iss=https%3A%2F%2Fmcp.notion.com HTTP/1.1"));
        assertEquals("access_denied", NotionLogin.callbackOf("GET /callback?error=access_denied HTTP/1.1").error());
        assertNull(NotionLogin.callbackOf("GET /favicon.ico HTTP/1.1"));
        assertNull(NotionLogin.callbackOf("GET /callback?code=%zz HTTP/1.1"));
        assertNull(NotionLogin.callbackOf(""));
    }

    @Test
    public void rejectsLoginRepliesFromElsewhere() {
        NotionLogin.Pending pending = new NotionLogin.Pending("app", "http://127.0.0.1:1/callback", "verifier", "state");
        String notion = "https://mcp.notion.com";
        assertTrue(NotionLogin.isReplyTo(pending, new NotionLogin.Callback("code", "state", notion, null)));
        assertFalse(NotionLogin.isReplyTo(pending, new NotionLogin.Callback("code", "other", notion, null)));
        assertFalse(NotionLogin.isReplyTo(pending, new NotionLogin.Callback("code", "state", "https://example.com", null)));
        assertFalse(NotionLogin.isReplyTo(pending, new NotionLogin.Callback("code", null, null, null)));
    }
}
