# SlimeNews

<img src="app/src/main/res/drawable-nodpi/slime_glasses.webp" width="260" alt="안경을 쓰고 신문을 읽는 슬라임">

뉴스는 점성이 있다.

기사에 형광펜을 칠하면 슬라임이 되고, 관련 있는 기사끼리 달라붙는 안드로이드 뉴스 앱이다.
SCSA 27기 앱 프로젝트로 만들었다. (임승현, 2026년 12월)

## 왜 만들었나

원래 구글 뉴스를 자주 썼다. 헤드라인을 훑기에는 좋은데, 알림이 시도 때도 없이 오고 기사가 너무 많아서 정작 하나를 제대로 읽기가 어려웠다. keep 해 둔 기사도 나중에 보면 뭘 읽었는지 기억이 안 났다.

뉴스레터도 답은 아니었다. 메일함에 쌓이기만 하고 거의 안 열었다. 남이 고른 기사를 남이 요약해 준 거라 읽어도 남는 게 없었고, 어제 읽은 내용과 오늘 내용이 이어지지도 않았다.

정보가 부족한 게 아니라 이어지지 않는 게 문제라고 봤다. 그래서 두 가지만 잡고 만들었다.

- **연결**: 내가 칠한 문장으로 기사와 기사를 잇는다
- **언제**: 뉴스를 읽을 수 있는 시간에만 연다

문장을 모아 선으로 잇는 LiquidText와, 웹페이지에 바로 형광펜을 칠하는 Web Highlights를 보고 아이디어를 얻었다.

## 화면

<img src="docs/images/map.png" width="280" alt="삼성과 클로드 기사 슬라임 세 개가 붙어 있는 모습">

삼성과 클로드 기사에 칠한 문장끼리 이어져서 슬라임 세 개가 붙었다. 흰 동그라미 안의 숫자는 칠한 문장 수다.

| 최신 뉴스 | 스크랩 | 보관함 | 업무 중 |
|:---:|:---:|:---:|:---:|
| <img src="docs/images/feed.png" width="190" alt="과학·테크 분야 최신 뉴스 목록"> | <img src="docs/images/scrap.png" width="190" alt="칠한 문장 두 개와 키워드가 있는 스크랩 화면"> | <img src="docs/images/archive.png" width="190" alt="보관함에서 LG를 검색한 결과"> | <img src="docs/images/lock.png" width="190" alt="노트북을 쓰는 슬라임이 있는 업무 중 잠금 화면"> |

**내 슬라임**은 앱을 켜면 처음 나오는 화면이다. 슬라임 하나가 기사 하나다. 문장을 많이 칠한 기사일수록 커진다(3문장까지). 엉뚱한 기사끼리 붙었으면 직접 떼면 되고, 한 번 뗀 쌍은 다시 붙지 않는다.

**최신 뉴스**에는 언론사 RSS로 받은 기사가 모인다. 기사를 누르면 언론사 페이지가 그대로 열리고, 문장을 길게 눌러 칠한다. 추천 기사는 조회수가 아니라 내가 칠한 문장에서 나온 단어로 고른다.

**스크랩**에는 칠한 문장과 키워드가 남는다. 이미 칠한 기사를 다시 누르면 원문보다 스크랩이 먼저 나온다.

**보관함**에서는 지금까지 칠한 기사를 검색하고, md 파일이나 노션으로 내보낼 수 있다.

브라우저나 블로그 앱에서 공유 버튼으로 SlimeNews를 고르면 뉴스가 아닌 글에도 칠할 수 있다.

## 하루 동안 이렇게 움직인다

현관에 비콘 하나, 사무실 책상에 NFC 태그 하나를 둔다고 가정했다.

| | 바뀌는 때 | 앱이 하는 일 |
|---|---|---|
| 집 | 현관 비콘이 잡힘 | 평소처럼 뉴스를 본다 |
| 출근길 | 현관 비콘이 끊김 | 밤새 모인 소식을 알림으로 보낸다 |
| 업무 중 | 책상 태그에 폰을 댐 | 뉴스를 잠그고 속보도 보내지 않는다 |
| 휴식 | '휴식 시간' 버튼 | 그동안 모인 소식을 팝업으로 띄운다 |
| 퇴근길 | 책상 태그에 한 번 더 댐 | 일하는 동안 모인 소식을 알림으로 보낸다 |

모은 소식은 같은 사건끼리 묶어서 최대 7개 토픽으로 보여 준다.

비콘이나 태그가 없어도 설정의 '상황 설정'에서 직접 바꿔 볼 수 있다. 태그에는 `slimenews://tag/desk` 주소 하나만 적으면 된다.

## 기사를 잇는 방법

처음에는 뜻이 비슷한 기사끼리만 이었더니 별 상관없는 기사까지 붙었다. 지금은 **흔하지 않은 단어가 하나 이상 겹치고, 뜻도 가까워야** 붙는다.

1. Kiwi로 제목과 칠한 문장에서 명사만 뽑는다. 드물게 나오는 단어일수록 점수가 높고, 제목에 나온 명사는 두 번 센다.
2. EmbeddingGemma로 글을 숫자 768개로 바꿔 뜻을 비교한다. 제목과 칠한 문장을 반반 섞는다.
3. 단어 점수 70%, 뜻 점수 30%로 기사마다 키워드를 6개까지 고른다.
4. 겹치는 단어와 뜻의 거리를 보고 슬라임을 붙인다. 얼마나 잘 붙을지는 설정의 '슬라임 연결성 지수'로 조절한다.

70:30은 결과를 보면서 손으로 맞춘 값이다.

형태소 분석기는 KOMORAN을 쓰다가 Kiwi로 바꿨다. KOMORAN은 '쿠팡', '엔비디아' 같은 이름을 조각내는 일이 많았는데 Kiwi는 온전히 뽑아냈다.

## 구조

서버가 없다. 키워드를 뽑고 기사를 잇는 계산은 전부 폰 안에서 한다.

```
View          내 슬라임 / 최신 뉴스 / 보관함 / 설정 / 원문 / 스크랩
  ↓
ViewModel     기사 / 하이라이트 / 슬라임·추천 / 백업
  ↓
Repository    저장과 읽기, RSS 새로고침
  ↓
Room          테이블 6개
```

부르는 건 위에서 아래로만 한다. 반대로 DB가 바뀌면 LiveData가 화면에 알려 준다.

기사 본문은 저장하지 않고 AI에도 넣지 않는다. 저장하는 건 칠한 문장, 제목, 언론사, 링크, 그리고 언론사가 RSS에 공개한 짧은 요약이다. 노션을 연결하면 칠한 문장과 요약이 내 노션으로 간다.

| | 쓴 것 |
|---|---|
| 언어, 화면 | Java 17, XML + View (슬라임 지도는 Canvas로 직접 그림) |
| 저장 | Room |
| 백그라운드 | WorkManager |
| 기사 받기 | RSS, Jsoup |
| 원문 | WebView + JavaScript |
| 장소 | BLE 비콘, NFC |
| AI | EmbeddingGemma 300M (LiteRT), Kiwi |

```
app/src/main/java/com/example/myapplication
├── ai          키워드 추출, 임베딩, 요약
├── backup      파일과 노션으로 내보내기
├── context     비콘, NFC, 출퇴근 세션, 모은 소식
├── data        Room, Repository, RSS
├── ui          화면
├── util
└── viewmodel
```

## 실행하기

안드로이드 8.0(API 26) 이상이고 arm64 폰이어야 한다. 에뮬레이터(x86)에는 Kiwi가 빠져 있어서 키워드 추출이 안 된다.

모델 파일은 커서 저장소에 올리지 못했다. 아래 두 가지를 따로 받아 넣어야 한다.

1. [Hugging Face litert-community](https://huggingface.co/litert-community/embeddinggemma-300m)에서 `embeddinggemma-300M_seq256_mixed-precision.tflite`를 받아 `app/src/main/assets/models/`에 넣는다.
2. [Kiwi v0.26.0](https://github.com/bab2min/Kiwi/releases/tag/v0.26.0)의 `kiwi_model_v0.26.0_base.tgz`를 풀고 `models/cong/base` 안의 파일을 `app/src/main/assets/kiwi/`에 넣는다. `multi.dict`와 `typo.dict`는 안 쓴다.

그다음 Android Studio에서 열고 실행하면 된다. 처음 켤 때는 모델을 복사하느라 조금 걸린다.

## 아쉬운 점

- 메모리를 많이 쓴다. 갤럭시 S9+에서 재 보니 모델을 올릴 때 660MB쯤, 2분쯤 지나 형태소 분석기가 내려가면 420MB쯤이었다.
- 모델이 들어가서 APK가 300MB가 넘는다.
- 모델 실행기를 Google Play 서비스에서 받는다. Play 서비스가 없는 폰에서는 겹치는 단어로만 기사를 잇는다.
- 비콘이 끊기면 무조건 출근으로 본다. 저녁에 편의점만 다녀와도 출근길이 된다.
- Gemini Nano로 요약하는 코드도 넣었는데, 지원하는 폰이 없어서 확인하지 못했다.

다음에는 PDF를 붙여 보고 싶다. 논문이나 보고서도 같은 방식으로 이을 수 있을 것 같다.

## 참고한 것

코드는 가져오지 않고 파일을 나누는 방식만 참고했다. 무엇을 보고 어디를 고쳤는지는 [리팩터링 노트](docs/refactoring-study.md)에 적어 두었다.

- [android-room-with-a-view](https://github.com/android/codelab-android-room-with-a-view): ViewModel 나누기
- [architecture-components-samples](https://github.com/android/architecture-components-samples)의 BasicSample: DAO 나누기
- [AntennaPod](https://github.com/AntennaPod/AntennaPod): RSS 예약과 실행 나누기
- [Omni-Notes](https://github.com/federicoiosue/Omni-Notes): 내보내기와 공유
- [material-components-android](https://github.com/material-components/material-components-android): 직접 그리는 View

Kiwi와 LiteRT는 Apache 2.0, jsoup은 MIT, EmbeddingGemma는 [Gemma 이용 조건](https://ai.google.dev/gemma/terms)을 따른다. 전문은 앱 설정의 '오픈소스 라이선스'에 있다.
