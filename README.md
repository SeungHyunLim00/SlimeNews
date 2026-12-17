<img src="app/src/main/res/drawable-nodpi/slime_glasses.webp" width="260" alt="SlimeNews">

SlimeNews
==================

**아래 오픈소스의 구조를 참고했습니다. 코드는 가져오지 않았습니다.**

| 저장소 | 참고한 점 | 적용한 곳 |
|---|---|---|
| [android-room-with-a-view](https://github.com/android/codelab-android-room-with-a-view) | ViewModel → Repository → DAO 기본형 | `NewsViewModel`을 기능별로 분리 |
| [architecture-components-samples](https://github.com/android/architecture-components-samples) (BasicSample) | ViewModel + LiveData + Room 구조 | DAO를 기사, 스크랩, 슬라임, 임베딩으로 분리 |
| [Omni-Notes](https://github.com/federicoiosue/Omni-Notes) | 내보내기, 공유 | 하이라이트 내보내기 |
| [AntennaPod](https://github.com/AntennaPod/AntennaPod) | RSS 갱신과 파싱 구조 | 새로고침 예약과 실행 분리, RSS 해석 분리 |
| [material-components-android](https://github.com/material-components/material-components-android) | 직접 그리는 View 구성 | 슬라임 지도 |

**SlimeNews**는 기사에 칠한 문장을 기준으로 관련 기사를 이어 주는 안드로이드 뉴스 앱입니다. Java와 XML View로
만들었으며, 키워드 추출과 기사 연결은 서버 없이 기기 안에서 처리합니다.

# 기능

**SlimeNews**는 언론사 RSS로 기사를 받아 옵니다. 기사 원문에서 문장을 길게 누르면 하이라이트가 저장되고,
하이라이트한 기사는 뉴스 지도에 슬라임으로 표시됩니다.

<img src="docs/images/map.png" width="280" alt="서로 붙어 있는 기사 슬라임 세 개">

- **뉴스 지도**: 같은 키워드가 있고 뜻이 가까운 기사끼리 붙습니다. 하이라이트가 많을수록 슬라임이 커지며, 연결은 직접 떼거나 붙일 수 있습니다.
- **추천**: 하이라이트에서 뽑은 키워드로 기사를 추천합니다.
- **스크랩과 보관함**: 하이라이트와 키워드를 기사별로 모아 보고 검색합니다.
- **내보내기**: 하이라이트를 Markdown 파일이나 Notion으로 내보냅니다.
- **공유로 열기**: 다른 앱에서 공유한 웹페이지에도 하이라이트할 수 있습니다.
- **상황별 전환**: BLE 비콘과 NFC 태그로 출퇴근을 감지합니다.

| 상황 | 조건 | 동작 |
|---|---|---|
| 집 | 현관 비콘 감지 | 뉴스 보기 |
| 출근길 | 현관 비콘 끊김 | 밤새 모인 소식 알림 |
| 업무 중 | 책상 NFC 태그 | 뉴스 잠금, 알림 중지 |
| 휴식 | 휴식 시간 버튼 | 모인 소식 팝업 |
| 퇴근길 | 책상 NFC 태그 | 업무 중 모인 소식 알림 |

비콘과 태그가 없으면 **설정 > 상황 설정**에서 직접 전환할 수 있습니다.

## 스크린샷

![최신 뉴스, 스크랩, 보관함, 업무 중 화면](docs/images/screenshots.png "최신 뉴스, 스크랩, 보관함, 업무 중 화면")

# 개발 환경

**SlimeNews**는 Gradle 빌드 시스템을 사용하며, Android Studio 최신 안정 버전에서 바로 열 수 있습니다.

| 항목 | 버전 |
|---|---|
| 언어 | Java 17 |
| minSdk | 26 (Android 8.0) |
| ABI | arm64-v8a |

AI 모델 파일은 용량 때문에 저장소에 포함되어 있지 않습니다. 빌드하기 전에 아래 파일을 넣어야 합니다.

| 파일 | 넣을 위치 |
|---|---|
| [EmbeddingGemma](https://huggingface.co/litert-community/embeddinggemma-300m)의 `embeddinggemma-300M_seq256_mixed-precision.tflite` | `app/src/main/assets/models/` |
| [Kiwi v0.26.0](https://github.com/bab2min/Kiwi/releases/tag/v0.26.0)의 `kiwi_model_v0.26.0_base.tgz`에서 `models/cong/base` 안의 파일 (`multi.dict`, `typo.dict` 제외) | `app/src/main/assets/kiwi/` |

> [!NOTE]
> x86 에뮬레이터용 Kiwi 라이브러리는 포함되어 있지 않습니다. arm64 기기에서 실행하세요.

# 아키텍처

**SlimeNews**는 [공식 아키텍처 가이드](https://developer.android.com/topic/architecture)를 참고한 MVVM 구조입니다.

```
View  →  ViewModel  →  Repository  →  Room / RSS
  ↑___________ LiveData ____________|
```

- 호출은 위에서 아래로만 합니다. 화면은 DB를 직접 열지 않습니다.
- DB가 바뀌면 LiveData가 알리고 화면을 다시 그립니다.
- 새로고침과 백업은 WorkManager로 예약합니다.
- 기사 본문은 저장하지 않으며 AI 모델에도 넣지 않습니다.

## 키워드와 기사 연결

1. [Kiwi](https://github.com/bab2min/Kiwi)로 제목과 하이라이트에서 명사를 뽑습니다.
2. EmbeddingGemma로 글을 768차원 벡터로 바꿔 뜻을 비교합니다.
3. 단어 점수 70%, 뜻 점수 30%를 합쳐 기사마다 키워드를 최대 6개 고릅니다.
4. 흔하지 않은 키워드가 겹치고 뜻이 기준보다 가까운 기사를 연결합니다. 기준은 **설정 > 슬라임 연결성 지수**로 조절합니다.

# 패키지 구조

앱은 `app` 모듈 하나이며, 역할별로 패키지를 나눴습니다.

| 패키지 | 역할 |
|---|---|
| `ui` | 화면, 슬라임 지도 |
| `viewmodel` | 화면 상태 |
| `data` | Repository, Room, RSS |
| `ai` | 명사 추출, 임베딩, 요약 |
| `context` | 비콘, NFC, 상황 전환, 모인 소식 |
| `backup` | 파일과 Notion 내보내기 |
| `util` | 공용 함수 |

# 빌드

`debug`와 `release` 빌드 변형이 있습니다. 개발할 때는 `debug`를 사용합니다.

```bash
./gradlew assembleDebug
```

`release`는 `~/SlimeNews-key/keystore.properties`의 서명 키를 사용합니다. 키가 없으면 서명되지 않은 APK가 만들어집니다.

# 테스트

키워드 추출, 기사 연결, RSS 해석, 하이라이트 위치 찾기, 백업, 슬라임 움직임을 JVM 단위 테스트로 확인합니다.

```bash
./gradlew testDebugUnitTest
```

# UI

[Material 3](https://m3.material.io/) 기반의 XML View로 만들었으며 다크 모드를 지원합니다. 목록은 RecyclerView를
사용하고, 슬라임 지도는 Canvas로 직접 그립니다.

# 성능

Galaxy S9+(Android 10), `debug` 빌드에서 잰 앱 메모리(PSS)입니다.

| 상태 | 메모리 |
|---|---|
| AI 모델을 모두 올린 뒤 | 약 660MB |
| 2분 뒤 Kiwi를 내린 상태 | 약 420MB |

APK 크기는 AI 모델을 포함해 약 300MB입니다.

> [!NOTE]
> LiteRT는 Google Play 서비스에서 받습니다. Play 서비스가 없는 기기에서는 겹치는 단어로만 기사를 연결합니다.

# 라이선스

| 구성 요소 | 라이선스 |
|---|---|
| EmbeddingGemma | [Gemma Terms of Use](https://ai.google.dev/gemma/terms) |
| Kiwi, LiteRT | Apache License 2.0 |
| jsoup | MIT License |

전문은 앱의 **설정 > 오픈소스 라이선스**에서 볼 수 있습니다.
