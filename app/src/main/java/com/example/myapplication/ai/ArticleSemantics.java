package com.example.myapplication.ai;

import androidx.annotation.Nullable;

import com.example.myapplication.data.WeightedKeyword;

import java.util.List;

/**
 * 한 기사에서 밑줄 친 문장들을 분석한 결과.
 *
 * @param signature 어떤 하이라이트 묶음으로 계산했는지 (하이라이트가 바뀌면 다시 계산)
 * @param vector    밑줄 친 문장들의 평균 임베딩 (모델이 없으면 null) → 버블 연결에 사용
 * @param keywords  제목 + 밑줄 친 문장의 핵심 단어 → 키워드 칩·관심 키워드·버블 연결
 * @param titleKeywords 기사 제목만의 핵심 단어 → 버블 제목 (밑줄과 상관없이 제목을 줄여 보여준다)
 */
public record ArticleSemantics(String signature, @Nullable float[] vector, List<WeightedKeyword> keywords,
                               List<WeightedKeyword> titleKeywords) {
}
