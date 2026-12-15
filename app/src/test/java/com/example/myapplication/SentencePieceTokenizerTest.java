package com.example.myapplication;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;

import com.example.myapplication.ai.SentencePieceTokenizer;

import org.junit.BeforeClass;
import org.junit.Test;

import java.io.FileInputStream;
import java.io.InputStream;
import java.util.List;

/**
 * Java 로 만든 SentencePiece 토크나이저가 공식 파이썬 sentencepiece 와 똑같은 id 를 내는지 확인한다.
 * (기대값은 파이썬 sentencepiece 0.2 로 같은 sentencepiece.model 을 인코딩한 결과. 하나라도 다르면 임베딩이 엉뚱해진다)
 */
public class SentencePieceTokenizerTest {

    private static SentencePieceTokenizer tokenizer;

    @BeforeClass
    public static void load() throws Exception {
        try (InputStream in = new FileInputStream("src/main/assets/models/sentencepiece.model")) {
            tokenizer = SentencePieceTokenizer.load(in);
        }
    }

    private static void check(String text, int... expected) {
        List<Integer> ids = tokenizer.encode(text);
        int[] actual = ids.stream().mapToInt(Integer::intValue).toArray();
        assertArrayEquals("토큰이 다름: " + text, expected, actual);
    }

    @Test
    public void specialIdsMatchModel() {
        assertEquals(262144, tokenizer.vocabSize());
        assertEquals(2, tokenizer.bosId);
        assertEquals(1, tokenizer.eosId);
        assertEquals(0, tokenizer.padId);
        assertEquals(3, tokenizer.unkId);
    }

    @Test
    public void koreanSentences() {
        check("한국은행이 기준금리를 동결했다", // 한국은행이 기준금리를 동결했다
                114216, 171443, 237077, 85311, 238499, 56079, 21110, 238861, 19551);
        check("title: none | text: 서울 아파트값 상승폭이 6주 연속 줄었다.",
                3250, 236787, 7293, 1109, 1816, 236787, 82358, 9182, 172167, 239687, 183328, 241207, 237077,
                236743, 236825, 237754, 38988, 60560, 28479, 236761);
        check("task: search result | query: 가계대출", // 가계대출
                8071, 236787, 3927, 1354, 1109, 7609, 236787, 8486, 238276, 237584, 238778);
    }

    @Test
    public void mixedEnglishDigitsAndSpaces() {
        check("AI 반도체  HBM4 2026년", // AI 반도체  HBM4 2026년 (공백 두 칸)
                12553, 25675, 237490, 238597, 138, 236814, 16070, 236812, 236743, 236778, 236771, 236778, 236825, 238322);
        check("줄바꿈\n\n두 번\t탭  공백   세 칸",
                240217, 238505, 242719, 108, 238689, 33520, 255968, 245699, 138, 238074, 240015, 139, 238040, 98746);
    }

    @Test
    public void symbolsAndEmoji() {
        check("😀 이모지와 ㄱ 자모, ①번 ★표시",
                242398, 4214, 238180, 210459, 32228, 9452, 238180, 236764, 85761, 238293, 50428, 238987, 237462);
        check("Gemini Nano가 \"요약\"을 했다… (종합)",
                77683, 2818, 67369, 237272, 623, 237586, 239114, 236775, 237293, 67027, 237064, 568, 239070, 238365, 236768);
    }

    @Test
    public void modelInputAddsBosEosAndPadding() {
        int[] input = tokenizer.modelInput("task: search result | query: 가계대출", 16);
        assertArrayEquals(new int[]{2, 8071, 236787, 3927, 1354, 1109, 7609, 236787, 8486, 238276, 237584, 238778, 1, 0, 0, 0},
                input);
        // 길면 BOS + 앞 14개 + EOS 로 자른다
        int[] cut = tokenizer.modelInput("task: search result | query: 가계대출", 8);
        assertArrayEquals(new int[]{2, 8071, 236787, 3927, 1354, 1109, 7609, 1}, cut);
    }
}
