package com.example.myapplication.ai;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;

/**
 * EmbeddingGemma(Gemma 3) 용 SentencePiece 토크나이저를 순수 Java 로 구현한 것.
 * (공식 라이브러리는 C++ 이라 안드로이드 Java 에서 바로 쓸 수 없다)
 *
 * sentencepiece.model 은 다음 설정의 BPE 모델이다 (2026-12 파이썬 sentencepiece 로 확인):
 * - 정규화 없음(identity), 공백은 '▁'(U+2581)로 바꾸고 맨 앞에 공백을 붙이지 않는다
 * - USER_DEFINED 조각("▁▁", "\n\n" 등)은 쪼개지 않고 한 덩어리로 먼저 맞춘다
 * - 어휘에 없는 글자는 UTF-8 바이트 조각(&lt;0xEA&gt; …)으로 바꾼다 (byte fallback)
 * 알고리즘은 공식 구현(bpe_model.cc)과 같다: 글자 단위로 나눈 뒤, 붙였을 때 어휘에 있는 이웃 쌍 중
 * 점수가 가장 높은(같으면 왼쪽) 쌍부터 계속 합친다.
 */
public final class SentencePieceTokenizer {

    // SentencePiece.Type (sentencepiece_model.proto)
    private static final int TYPE_NORMAL = 1;
    private static final int TYPE_UNKNOWN = 2;
    private static final int TYPE_CONTROL = 3;
    private static final int TYPE_USER_DEFINED = 4;
    private static final int TYPE_BYTE = 6;
    private static final int TYPE_UNUSED = 5;

    private static final char SPACE_SYMBOL = '▁';

    /** 합칠 수 있는 조각 (NORMAL·USER_DEFINED·UNUSED) → id */
    private final Map<String, Integer> pieces = new HashMap<>();
    /** CONTROL·UNKNOWN·BYTE 조각 → id */
    private final Map<String, Integer> reserved = new HashMap<>();
    private final float[] scores;
    /** USER_DEFINED 조각의 앞부분 사전 (가장 긴 일치를 찾기 위함) */
    private final Map<String, Boolean> userDefinedPrefixes = new HashMap<>();
    private int maxUserDefinedLength = 0;
    private final int[] byteIds = new int[256];

    public final int bosId;
    public final int eosId;
    public final int padId;
    public final int unkId;

    private SentencePieceTokenizer(List<String> pieceList, List<Float> scoreList, List<Integer> typeList) {
        scores = new float[pieceList.size()];
        int unk = 0;
        for (int i = 0; i < pieceList.size(); i++) {
            String piece = pieceList.get(i);
            int type = typeList.get(i);
            scores[i] = scoreList.get(i);
            if (type == TYPE_NORMAL || type == TYPE_USER_DEFINED || type == TYPE_UNUSED) {
                pieces.put(piece, i);
            } else {
                reserved.put(piece, i);
            }
            if (type == TYPE_USER_DEFINED) {
                for (int len = 1; len <= piece.length(); len++) {
                    userDefinedPrefixes.merge(piece.substring(0, len), len == piece.length(), Boolean::logicalOr);
                }
                maxUserDefinedLength = Math.max(maxUserDefinedLength, piece.length());
            }
            if (type == TYPE_BYTE && piece.length() == 6 && piece.startsWith("<0x")) {
                byteIds[Integer.parseInt(piece.substring(3, 5), 16)] = i;
            }
            if (type == TYPE_UNKNOWN) unk = i;
        }
        unkId = unk;
        bosId = idOrDefault("<bos>", 2);
        eosId = idOrDefault("<eos>", 1);
        padId = idOrDefault("<pad>", 0);
    }

    private int idOrDefault(String piece, int fallback) {
        Integer id = reserved.get(piece);
        return id != null ? id : fallback;
    }

    public int vocabSize() {
        return scores.length;
    }

    /** sentencepiece.model (protobuf) 을 읽는다 */
    public static SentencePieceTokenizer load(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[1 << 16];
        int n;
        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        return parse(out.toByteArray());
    }

    // ───────────────────────── protobuf 읽기 (필요한 필드만) ─────────────────────────

    private static SentencePieceTokenizer parse(byte[] data) throws IOException {
        List<String> pieceList = new ArrayList<>();
        List<Float> scoreList = new ArrayList<>();
        List<Integer> typeList = new ArrayList<>();
        ProtoReader r = new ProtoReader(data, 0, data.length);
        while (r.hasMore()) {
            int tag = (int) r.varint();
            int field = tag >>> 3;
            int wire = tag & 7;
            if (field == 1 && wire == 2) { // repeated SentencePiece pieces = 1
                int len = (int) r.varint();
                ProtoReader p = new ProtoReader(data, r.pos, r.pos + len);
                String piece = "";
                float score = 0f;
                int type = TYPE_NORMAL;
                while (p.hasMore()) {
                    int t = (int) p.varint();
                    int f = t >>> 3;
                    int w = t & 7;
                    if (f == 1 && w == 2) piece = p.string();
                    else if (f == 2 && w == 5) score = p.fixed32Float();
                    else if (f == 3 && w == 0) type = (int) p.varint();
                    else p.skip(w);
                }
                pieceList.add(piece);
                scoreList.add(score);
                typeList.add(type);
                r.pos += len;
            } else {
                r.skip(wire); // trainer_spec, normalizer_spec 등은 위에 적은 값으로 고정
            }
        }
        if (pieceList.isEmpty()) throw new IOException("sentencepiece.model 에 조각이 없어요");
        return new SentencePieceTokenizer(pieceList, scoreList, typeList);
    }

    private static final class ProtoReader {
        final byte[] data;
        int pos;
        final int end;

        ProtoReader(byte[] data, int pos, int end) {
            this.data = data;
            this.pos = pos;
            this.end = end;
        }

        boolean hasMore() {
            return pos < end;
        }

        long varint() throws IOException {
            long result = 0;
            int shift = 0;
            while (shift < 64) {
                if (pos >= end) throw new IOException("protobuf varint 가 잘렸어요");
                byte b = data[pos++];
                result |= (long) (b & 0x7F) << shift;
                if ((b & 0x80) == 0) return result;
                shift += 7;
            }
            throw new IOException("protobuf varint 가 너무 길어요");
        }

        String string() throws IOException {
            int len = (int) varint();
            String s = new String(data, pos, len, StandardCharsets.UTF_8);
            pos += len;
            return s;
        }

        float fixed32Float() {
            float f = ByteBuffer.wrap(data, pos, 4).order(ByteOrder.LITTLE_ENDIAN).getFloat();
            pos += 4;
            return f;
        }

        void skip(int wire) throws IOException {
            switch (wire) {
                case 0 -> varint();
                case 1 -> pos += 8;
                case 2 -> {
                    // 주의: pos += varint() 로 쓰면 varint() 가 pos 를 옮기기 전의 값에 더해져 어긋난다
                    int len = (int) varint();
                    pos += len;
                }
                case 5 -> pos += 4;
                default -> throw new IOException("지원하지 않는 protobuf wire type " + wire + " (위치 " + pos + ")");
            }
        }
    }

    // ───────────────────────── 인코딩 ─────────────────────────

    /** 한 조각 (이중 연결 리스트의 노드) */
    private static final class Symbol {
        String piece;
        int prev;
        int next;
        boolean frozen; // USER_DEFINED 조각은 더 합치지 않는다
    }

    /** 합칠 후보 쌍 */
    private record Pair(int left, int right, float score, int size) {
    }

    /** 텍스트 → 토큰 id (BOS/EOS 는 붙이지 않음) */
    public List<Integer> encode(String text) {
        String normalized = text.replace(' ', SPACE_SYMBOL);
        List<Symbol> symbols = new ArrayList<>();

        // 1) 글자 단위로 나누기 (USER_DEFINED 조각은 가장 긴 것을 통째로)
        int i = 0;
        while (i < normalized.length()) {
            int len = userDefinedMatch(normalized, i);
            boolean frozen = len > 0;
            if (len == 0) len = Character.charCount(normalized.codePointAt(i));
            Symbol s = new Symbol();
            s.piece = normalized.substring(i, i + len);
            s.frozen = frozen;
            s.prev = symbols.size() - 1;
            s.next = -1;
            if (!symbols.isEmpty()) symbols.get(symbols.size() - 1).next = symbols.size();
            symbols.add(s);
            i += len;
        }

        // 2) 점수가 높은 이웃 쌍부터 합치기
        PriorityQueue<Pair> agenda = new PriorityQueue<>((a, b) -> {
            if (a.score != b.score) return Float.compare(b.score, a.score);
            return Integer.compare(a.left, b.left);
        });
        for (int k = 0; k + 1 < symbols.size(); k++) addPair(symbols, agenda, k, k + 1);
        while (!agenda.isEmpty()) {
            Pair top = agenda.poll();
            Symbol left = symbols.get(top.left);
            Symbol right = symbols.get(top.right);
            if (left.piece.isEmpty() || right.piece.isEmpty()
                    || left.piece.length() + right.piece.length() != top.size
                    || left.next != top.right) {
                continue; // 이미 다른 쌍에 합쳐진 낡은 후보
            }
            left.piece = left.piece + right.piece;
            left.next = right.next;
            if (right.next >= 0) symbols.get(right.next).prev = top.left;
            right.piece = "";
            addPair(symbols, agenda, left.prev, top.left);
            addPair(symbols, agenda, top.left, left.next);
        }

        // 3) 조각 → id (어휘에 없으면 UTF-8 바이트 조각으로)
        List<Integer> ids = new ArrayList<>();
        for (int k = 0; k >= 0 && k < symbols.size(); k = symbols.get(k).next) {
            String piece = symbols.get(k).piece;
            Integer id = reserved.get(piece);
            if (id == null) id = pieces.get(piece);
            if (id != null) {
                ids.add(id);
            } else {
                for (byte b : piece.getBytes(StandardCharsets.UTF_8)) ids.add(byteIds[b & 0xFF]);
            }
        }
        return ids;
    }

    private void addPair(List<Symbol> symbols, PriorityQueue<Pair> agenda, int left, int right) {
        if (left < 0 || right < 0) return;
        Symbol l = symbols.get(left);
        Symbol r = symbols.get(right);
        if (l.frozen || r.frozen) return;
        String merged = l.piece + r.piece;
        Integer id = pieces.get(merged);
        if (id == null) return;
        agenda.add(new Pair(left, right, scores[id], merged.length()));
    }

    /** pos 에서 시작하는 가장 긴 USER_DEFINED 조각의 길이 (없으면 0) */
    private int userDefinedMatch(String s, int pos) {
        int best = 0;
        int limit = Math.min(s.length() - pos, maxUserDefinedLength);
        for (int len = 1; len <= limit; len++) {
            Boolean complete = userDefinedPrefixes.get(s.substring(pos, pos + len));
            if (complete == null) break; // 이 길이로 시작하는 조각이 없음
            if (complete) best = len;
        }
        return best;
    }

    /**
     * 모델 입력 만들기: [BOS] + 토큰(최대 length-2개) + [EOS] + PAD… (길이 length)
     * (공식 예제 litert-samples semantic_similarity 와 같은 방식)
     */
    public int[] modelInput(String text, int length) {
        List<Integer> ids = encode(text);
        int[] out = new int[length];
        java.util.Arrays.fill(out, padId);
        out[0] = bosId;
        int n = Math.min(ids.size(), length - 2);
        for (int k = 0; k < n; k++) out[k + 1] = ids.get(k);
        out[n + 1] = eosId;
        return out;
    }
}
