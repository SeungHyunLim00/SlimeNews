package com.example.myapplication.backup;

import androidx.annotation.Nullable;

import java.io.BufferedReader;
import java.io.Closeable;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;

/**
 * 브라우저에서 로그인을 마친 결과를 받는 아주 작은 서버. 휴대폰 안(127.0.0.1)에서만 열리고 로그인하는 동안만 산다.
 *
 * <p>노션 MCP가 쓰는 로그인 라이브러리는 slimenews:// 같은 앱 주소로 돌려보내는 것을 기본으로 막고, https나 이
 * 기기 자신의 주소만 받는다.
 */
public final class NotionLoginServer implements Closeable {

    private static final int WAIT_MS = 10 * 60_000;
    private static final int READ_TIMEOUT_MS = 5_000;

    /** 주소에 로그인 코드를 싣지 않는다. 앱을 다시 여는 데만 쓴다 (AndroidManifest의 intent-filter) */
    private static final String PAGE = "<!doctype html><html lang=\"ko\"><meta charset=\"utf-8\">"
            + "<meta name=\"viewport\" content=\"width=device-width\"><title>SlimeNews</title>"
            + "<body style=\"font-family:sans-serif;text-align:center;padding-top:30vh\">"
            + "<p>SlimeNews 앱으로 돌아가 주세요.</p>"
            + "<p><a href=\"slimenews://notion/done\">앱으로 돌아가기</a></p>"
            + "<script>location.href=\"slimenews://notion/done\"</script>";

    private final ServerSocket socket;
    private final NotionLogin.Pending pending;

    NotionLoginServer(String clientId) throws IOException {
        socket = new ServerSocket(0, 5, InetAddress.getByAddress(new byte[]{127, 0, 0, 1})); // 0 = 빈 포트 아무거나
        pending = NotionLogin.begin(clientId, socket.getLocalPort());
    }

    /** 브라우저로 열 로그인 주소 */
    public String loginUrl() {
        return NotionLogin.authorizeUrl(pending);
    }

    NotionLogin.Pending pending() {
        return pending;
    }

    /**
     * 로그인 결과가 올 때까지 기다린다. 브라우저가 아이콘을 달라고 하거나 다른 앱이 말을 걸 수도 있어서, 이 로그인에
     * 대한 답이 아니면 흘려보낸다.
     *
     * @return 10분이 지났거나 그 전에 close가 불렸으면 null
     */
    @Nullable
    NotionLogin.Callback await() {
        long deadline = System.nanoTime() + WAIT_MS * 1_000_000L;
        while (true) {
            long left = (deadline - System.nanoTime()) / 1_000_000L;
            try (Socket client = accept((int) Math.max(1, left))) {
                NotionLogin.Callback callback = read(client);
                boolean mine = callback != null && NotionLogin.isReplyTo(pending, callback);
                answer(client, mine);
                if (mine) {
                    return callback;
                }
            } catch (IOException e) {
                return null;
            }
        }
    }

    private Socket accept(int timeoutMs) throws IOException {
        socket.setSoTimeout(timeoutMs);
        return socket.accept();
    }

    /** 첫 줄 "GET /callback?code=... HTTP/1.1"만 있으면 된다. */
    private static NotionLogin.Callback read(Socket client) {
        try {
            client.setSoTimeout(READ_TIMEOUT_MS);
            String line = new BufferedReader(
                    new InputStreamReader(client.getInputStream(), StandardCharsets.UTF_8)).readLine();
            return line == null ? null : NotionLogin.callbackOf(line);
        } catch (IOException e) {
            return null;
        }
    }

    /** 사용자가 브라우저를 먼저 닫았으면 답을 보낼 수 없지만, 결과는 이미 받았으니 괜찮다. */
    private static void answer(Socket client, boolean mine) {
        byte[] body = (mine ? PAGE : "").getBytes(StandardCharsets.UTF_8);
        String head = "HTTP/1.1 " + (mine ? "200 OK" : "404 Not Found") + "\r\n"
                + "Content-Type: text/html; charset=utf-8\r\n"
                + "Content-Length: " + body.length + "\r\n"
                + "Cache-Control: no-store\r\n"
                + "Connection: close\r\n\r\n";
        try {
            OutputStream out = client.getOutputStream();
            out.write(head.getBytes(StandardCharsets.US_ASCII));
            out.write(body);
            out.flush();
        } catch (IOException ignored) {
        }
    }

    @Override
    public void close() {
        try {
            socket.close();
        } catch (IOException ignored) {
        }
    }
}
