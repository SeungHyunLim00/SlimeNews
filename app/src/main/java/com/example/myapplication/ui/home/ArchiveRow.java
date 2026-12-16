package com.example.myapplication.ui.home;

import androidx.annotation.Nullable;

import com.example.myapplication.data.ScrapGroup;
import com.example.myapplication.data.ScrapSummary;
import com.example.myapplication.data.WeightedKeyword;

import java.util.List;

/** 보관함 목록의 한 줄. 종류가 네 가지고, 모두 record라서 equals로 내용이 바뀌었는지 알 수 있다. */
interface ArchiveRow {

    /** 같은 줄인지 알아보는 이름. 카드가 아닌 줄은 화면에 하나씩만 있다. */
    String key();

    @Override
    boolean equals(Object other);

    record Empty() implements ArchiveRow {
        @Override
        public String key() {
            return "empty";
        }
    }

    record Interests(List<WeightedKeyword> keywords) implements ArchiveRow {
        @Override
        public String key() {
            return "interests";
        }
    }

    /** @param slime 제목 옆에 안경 쓴 슬라임을 보여 줄지 */
    record Heading(String text, boolean slime) implements ArchiveRow {
        @Override
        public String key() {
            return "heading";
        }
    }

    record Scrap(ScrapGroup group, @Nullable ScrapSummary summary, boolean summarizing) implements ArchiveRow {
        @Override
        public String key() {
            return "scrap:" + group.article().id();
        }
    }
}
