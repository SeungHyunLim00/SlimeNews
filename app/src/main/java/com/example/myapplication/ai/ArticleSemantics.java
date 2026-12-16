package com.example.myapplication.ai;

import androidx.annotation.Nullable;

import com.example.myapplication.data.WeightedKeyword;

import java.util.List;

/**
 * 기사 하나의 제목과 밑줄 친 문장을 분석한 결과.
 *
 * @param signature     어떤 하이라이트 묶음으로 계산했는지. 하이라이트가 바뀌면 다시 계산한다
 * @param vector        제목과 밑줄을 합친 임베딩. 버블을 잇는 데 쓴다. 모델이 없으면 null
 * @param keywords      제목과 밑줄의 핵심 단어. 키워드 칩과 관심 키워드에 쓴다
 * @param titleKeywords 제목만의 핵심 단어. 버블 제목에 쓴다
 * @param nouns         제목과 밑줄에 나온 명사 전부. 버블을 잇는 데 쓴다
 */
public record ArticleSemantics(String signature, @Nullable float[] vector, List<WeightedKeyword> keywords,
                               List<WeightedKeyword> titleKeywords, List<Noun> nouns) {
}
