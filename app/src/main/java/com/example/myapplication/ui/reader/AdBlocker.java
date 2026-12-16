package com.example.myapplication.ui.reader;

import android.content.Context;
import android.net.Uri;
import android.webkit.WebResourceResponse;

import androidx.annotation.Nullable;

import java.io.ByteArrayInputStream;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/**
 * 원문 화면 광고 가리기 (AdBlock·Brave 와 같은 방식, 아주 작은 버전).
 * 1) 광고·추적 서버로 가는 요청을 막는다 (주소의 호스트가 아래 목록이거나 그 하위 도메인이면 빈 응답)
 * 2) 페이지가 뜨면 남은 광고 자리(배너 틀, 추천 광고 박스)를 CSS 로 숨긴다
 * 기사 본문·사진은 막지 않는다. 설정 탭에서 끌 수 있다.
 */
public final class AdBlocker {
    private AdBlocker() {
    }

    private static final String PREFS = "ui";
    private static final String KEY_ENABLED = "block_ads";

    /** 광고·추적 서버 (국내 언론사에서 자주 보이는 광고망 포함) */
    private static final Set<String> HOSTS = new HashSet<>(Arrays.asList(
            // 구글 광고
            "doubleclick.net", "googlesyndication.com", "googleadservices.com", "adservice.google.com",
            "adservice.google.co.kr", "googletagservices.com", "pagead2.googlesyndication.com",
            "imasdk.googleapis.com",
            // 해외 광고망·추천 광고
            "adnxs.com", "taboola.com", "outbrain.com", "criteo.com", "criteo.net", "amazon-adsystem.com",
            "pubmatic.com", "rubiconproject.com", "openx.net", "casalemedia.com", "smartadserver.com",
            "teads.tv", "teads.com", "adsrvr.org", "yieldmo.com", "sharethrough.com", "3lift.com",
            "moatads.com", "scorecardresearch.com", "quantserve.com", "adform.net", "bidswitch.net",
            "popin.cc", "mgid.com", "revcontent.com", "zemanta.com", "media.net", "adroll.com",
            "taboola.map.fastly.net", "ads.yahoo.com", "advertising.com",
            // 국내 광고망
            "mobon.net", "mediacategory.com", "dable.io", "adfit.kakao.com", "display.ad.daum.net",
            "ad.daum.net", "t1.daumcdn.net/adfit", "veta.naver.com", "siape.veta.naver.com",
            "adcr.naver.com", "realclick.co.kr", "adop.cc", "adpnut.com", "cauly.co.kr", "mman.kr",
            "interworksmedia.co.kr", "tenping.kr", "wisebirds.ai", "targetpush.co.kr", "adinc.co.kr",
            "adbinfo.co.kr", "exelbid.com", "mediawill.co.kr", "adtive.com", "netinsight.co.kr",
            "admixer.co.kr", "adlibr.com", "nasmedia.co.kr", "ad.about.co.kr", "ads.mtgroup.kr",
            "click.mobon.net", "acrosspf.com", "adspider.co.kr",
            // 쿠팡 파트너스 광고 (기사 옆·사이의 '쿠팡' 상품 광고)
            "ads-partners.coupang.com", "partners.coupang.com", "link.coupang.com", "coupa.ng",
            "coupangcdn.com",
            // 그 밖에 국내 언론사에서 보이는 광고·제휴 광고
            "adpopcorn.com", "adfork.co.kr", "linkprice.com", "lpweb.kr", "tg360tech.com",
            "widerplanet.com", "adbrix.io", "aceplanet.co.kr", "aceproject.co.kr", "pltform.co.kr"));

    /** 남은 광고 자리 숨기기 (본문을 가리지 않도록 광고 전용 이름만) */
    private static final String HIDE_CSS =
            "ins.adsbygoogle,[id^='div-gpt-ad'],[id^='google_ads'],[id*='taboola'],[class*='taboola'],"
            + "[id*='outbrain'],[class*='OUTBRAIN'],[class*='dable'],[id*='dable'],[class*='mobon'],[id*='mobon'],"
            + "[class*='adfit'],[id*='adfit'],iframe[src*='doubleclick'],iframe[src*='googlesyndication'],"
            + "iframe[src*='mediacategory'],iframe[src*='mobon'],iframe[src*='adfit'],iframe[id*='google_ads'],"
            + "[class~='ad_wrap'],[class~='ad-wrap'],[class~='ad_box'],[class~='ad-box'],[class~='adBox'],"
            + "[class~='ad_banner'],[class~='ad-banner'],[class~='banner_ad'],[class~='advertisement'],"
            + "[id^='ad_'],[id^='AD_'],[class^='ad_area'],[class*='ad-container'],[class*='adsense'],"
            // 쿠팡 파트너스: 위젯 틀·상품 링크 묶음
            + "iframe[src*='coupang'],[id*='coupang'],[class*='coupang'],a[href*='link.coupang.com'],"
            + "a[href*='coupa.ng'],ins[class*='coupang']"
            + "{display:none !important;height:0 !important;min-height:0 !important;}"
            // :has 를 모르는 옛 WebView 에서 위 규칙 전체가 무시되지 않도록 따로 둔다
            + "div:has(> iframe[src*='coupang']){display:none !important;}";

    /** 페이지에 넣을 스크립트 (광고 자리 숨기기). 나중에 늦게 붙는 광고도 숨기도록 style 태그로 */
    public static final String HIDE_SCRIPT = "(function(){if(document.getElementById('__slime_noads'))return;"
            + "var s=document.createElement('style');s.id='__slime_noads';s.textContent=\""
            + HIDE_CSS.replace("\"", "\\\"") + "\";(document.head||document.documentElement).appendChild(s);})()";

    public static boolean isEnabled(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_ENABLED, true);
    }

    public static void setEnabled(Context context, boolean on) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_ENABLED, on).apply();
    }

    /** 광고 서버로 가는 요청이면 빈 응답, 아니면 null (그대로 받기) */
    @Nullable
    public static WebResourceResponse intercept(Uri url) {
        if (!isAd(url)) return null;
        return new WebResourceResponse("text/plain", "utf-8", new ByteArrayInputStream(new byte[0]));
    }

    static boolean isAd(Uri url) {
        String host = url.getHost();
        if (host == null) return false;
        host = host.toLowerCase(Locale.ROOT);
        String path = url.getPath() == null ? "" : url.getPath();
        // 호스트와 그 상위 도메인을 차례로 확인 (ads.example.co.kr → example.co.kr → co.kr)
        String h = host;
        while (true) {
            if (HOSTS.contains(h)) return true;
            int dot = h.indexOf('.');
            if (dot < 0) break;
            h = h.substring(dot + 1);
        }
        // 호스트 + 경로로 적힌 것 (예: t1.daumcdn.net/adfit)
        return HOSTS.contains(host + "/" + firstSegment(path));
    }

    private static String firstSegment(String path) {
        String p = path.startsWith("/") ? path.substring(1) : path;
        int slash = p.indexOf('/');
        return slash < 0 ? p : p.substring(0, slash);
    }
}
