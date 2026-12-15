package com.example.myapplication;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.example.myapplication.util.ArticleUrls;

import org.junit.Test;

/** 원문 화면에서 '기사 페이지인지' 판단 */
public class ArticleUrlsTest {

    @Test
    public void mobileAddressOfSameArticleIsSameDocument() {
        // 세계일보: 휴대폰에서는 www → m. 모바일 주소로 스스로 넘어간다
        assertTrue(ArticleUrls.sameDocument(
                "https://m.segye.com/view/20261214513469",
                "https://www.segye.com/newsView/20261214513469"));
        // 쿼리·끝 슬래시만 다른 경우
        assertTrue(ArticleUrls.sameDocument(
                "https://www.khan.co.kr/article/202612142013005?utm_source=khan_rss",
                "https://www.khan.co.kr/article/202612142013005/"));
    }

    @Test
    public void otherArticlesOrSitesAreNotSameDocument() {
        // 같은 언론사의 다른 기사
        assertFalse(ArticleUrls.sameDocument(
                "https://m.segye.com/view/20261214513470",
                "https://www.segye.com/newsView/20261214513469"));
        // 다른 사이트에 같은 숫자
        assertFalse(ArticleUrls.sameDocument(
                "https://example.com/view/20261214513469",
                "https://www.segye.com/newsView/20261214513469"));
        // 기사 번호가 짧으면(목록 페이지 번호 등) 같은 기사로 보지 않는다
        assertFalse(ArticleUrls.sameDocument("https://m.segye.com/list/3", "https://www.segye.com/newsView/3"));
    }
}
