# SlimeNews 구조 공부 노트

공개된 안드로이드 앱 다섯 개와 비교하면서 코드를 정리한 기록이다. 2026년 12월, `refactor/reference-cleanup` 브랜치에서 했다.

## 전체 그림

```
화면 (ui/)                탭과 화면. 그리기와 누르기만 한다
   │  changes()를 지켜보다가 값을 다시 읽는다
ViewModel (viewmodel/)    화면에 필요한 상태를 들고 있는다
   │
Repository (data/)        데이터가 어디서 오는지 아는 유일한 곳
   ├─ DAO (data/local/)   Room. 저장된 것
   └─ RSS (data/remote/)  언론사 피드. 새로 받는 것
```

위에서 아래로만 부른다. `data/`는 `ui/`를 모른다. 아래쪽에서 생긴 변화는 LiveData로 올라온다.

기사 하나가 화면에 나오기까지:

1. `RefreshManager`가 새로고침을 예약한다.
2. `RefreshWorker`가 깨어나 `NewsRefresher`를 부른다.
3. `RssNewsSource`가 피드를 받고 `RssParser`가 읽는다.
4. `ArticleDao`가 저장한다. 3일(읽었거나 버블에 추가한 기사는 8일) 지난 것은 지운다. 밑줄 친 기사는 지우지 않는다.
5. Room이 목록이 바뀌었다고 LiveData로 알린다.
6. `NewsViewModel`이 받아서 `changes()`를 울리고, `FeedTab`이 다시 그린다.

새로고침이 화면에 직접 "다 됐어"라고 말하지 않는 게 핵심이다. DB만 고치면 화면은 알아서 따라온다.

## 어디서 무엇을 배웠나

### 1. Room 코드랩 → ViewModel, 목록 어댑터

[codelab-android-room-with-a-view](https://github.com/android/codelab-android-room-with-a-view)는 파일마다 하는 일이 하나다.

- 662줄이던 `NewsViewModel`을 기능별로 나눴다. 기사는 `NewsViewModel`, 하이라이트는 `ScrapViewModel`, 버블과 추천은 `InsightsViewModel`, 백업은 `BackupViewModel`.
- 탭 안에 있던 어댑터를 밖으로 뺐다. `WordListAdapter`와 `WordViewHolder`처럼 `ArticleListAdapter`와 `ArticleViewHolder`가 짝이다. 뷰를 만드는 `create()`와 값을 넣는 `bind()`만 보면 된다.

```java
public void onBindViewHolder(ArticleViewHolder holder, int position) {
    holder.bind(getItem(position), navigator);
}
```

`FeedItem`은 record라서 `equals()`가 모든 값을 비교한다. `DiffUtil`이 바뀐 줄만 다시 그릴 때 그대로 쓴다.

### 2. BasicSample → Repository와 DAO

[architecture-components-samples](https://github.com/android/architecture-components-samples)의 BasicSample은 테이블마다 DAO가 있고, 스레드는 `AppExecutors` 한곳에서 빌려 쓴다.

- `NewsDao` 하나를 `ArticleDao`, `ScrapDao`, `BubbleDao`, `EmbeddingDao`로 나눴다.
- `AppExecutors`를 만들었다. DB에 쓰는 스레드는 하나뿐이다. 여러 개면 칠하고 바로 지운 문장이 되살아날 수 있다.

### 3. AntennaPod → 새로고침, RSS, 설정

[AntennaPod](https://github.com/AntennaPod/AntennaPod)는 팟캐스트 앱이라 피드를 주기적으로 받는다는 점이 우리와 같다.

- `FeedUpdateManager`는 예약만, `FeedUpdateWorker`는 일만 한다. 우리도 `RefreshManager`와 `RefreshWorker`로 나눴다.
- 파서는 날짜(`RssDates`), 글 다듬기(`RssText`), 기사 읽기(`RssParser`)로 나눴다. 날짜 형식이 이상한 언론사가 나오면 `RssDates`만 보면 된다.
- 설정은 주제마다 클래스를 두고 `setupXxx()`로 나눈다. 백업 부분을 `BackupSettings`로 뺐다.

WorkManager의 주기 작업은 15분보다 자주 돌 수 없다. 화면을 보는 동안은 5분마다 받고 싶어서, 한 번짜리 작업을 5분 뒤로 걸고 끝나면 다음 것을 또 건다.

### 4. Omni-Notes → 내보내기와 공유

[Omni-Notes](https://github.com/federicoiosue/Omni-Notes)는 백업을 화면에서 떼어 helper에 모아 둔다.

- 글을 만드는 일(`ScrapExport`), 파일로 쓰는 일(`ArchiveExporter`), 공유창을 띄우는 일(`ShareSheet`)이 따로다.
- `ScrapExport`, `BackupFile`, `NotionSync`, `NotionText`는 안드로이드 클래스를 쓰지 않는다. 그래서 폰 없이 단위 테스트가 된다.

### 5. Material Components → 버블 지도

[material-components-android](https://github.com/material-components/material-components-android)의 뷰는 색과 크기를 XML 속성으로 받고, 그리는 일을 Drawable에 맡긴다. 1107줄이던 `GooMapView`를 이렇게 나눴다.

| 파일 | 하는 일 |
| --- | --- |
| `BubblePhysics` | 버블이 어디로 움직일지 계산한다. 안드로이드를 모른다 |
| `MapCamera` | 지도의 어디를 얼마나 크게 보는지 |
| `BubbleRenderer`, `GooBridge` | 캔버스에 그린다 |
| `BubbleAccessibility` | TalkBack이 버블을 하나씩 읽게 해 준다 |
| `GooMapView` | 터치를 받고 위의 넷을 이어 준다 |

계산을 떼어 내니 "이어진 버블은 가까이 붙는다" 같은 것을 `BubblePhysicsTest`로 확인할 수 있다.

## 숫자로 보면

| 파일 | 전 | 후 |
| --- | ---: | ---: |
| `GooMapView` | 1107줄 | 472줄 |
| `NewsViewModel` | 662줄 | 224줄 |
| `MainActivity` | 664줄 | 598줄 |
| `FeedTab` | 456줄 | 316줄 |
| `ArchiveTab` | 336줄 | 211줄 |
| `SettingsTab` | 256줄 | 65줄 |
| `RssParser` | 205줄 | 130줄 |

코드가 사라진 게 아니라 옮겨 간 것이다. 전체 줄 수는 오히려 늘었다. 대신 파일 하나를 열었을 때 한 가지만 생각하면 된다.

## 정리하다가 찾은 버그

- **새 기사 수가 부풀려졌다.** 피드에는 3일 넘은 기사도 섞여 있다. 넣자마자 지우면서도 새 기사로 세고 있었다. 이제 넣기 전에 거른다.
- **스크랩 화면 제목이 상태 표시줄과 겹쳤다.** 아직 화면에 붙지 않은 뷰가 여백을 요청하면 안드로이드가 그냥 무시한다. 붙은 뒤에 요청하도록 바꿨다.

## 주석은 이렇게 썼다

- 코드를 읽으면 아는 것은 적지 않는다. 왜 그렇게 했는지와 빠지기 쉬운 함정을 적는다.
- 클래스 설명은 한두 문장으로 시작하고, 더 필요하면 `<p>`로 이어 쓴다.
- 바뀐 내력은 커밋에 있으니 주석에는 지금 이야기만 쓴다.

## 일부러 안 바꾼 것

- `ReaderScreen`(601줄)과 `ContextActivity`(524줄). 나눌 수 있지만 이번 비교 대상이 아니었다. 다음에 손댄다면 여기부터다.
- 모듈 나누기. AntennaPod는 모듈이 수십 개지만 이 앱은 하나로 충분하다.
- Hilt 같은 의존성 주입 도구. 지금은 `NewsRepository.get(context)`로 된다.

AntennaPod와 Omni-Notes는 GPL-3.0이라 구조만 참고했고 코드는 가져오지 않았다.

## 따라 읽는 순서

1. `ScrapViewModel` (95줄). ViewModel이 어떻게 생겼는지 가장 짧게 볼 수 있다.
2. `ArticleListAdapter`와 `ArticleViewHolder`
3. `RefreshManager`, `RefreshWorker`, `NewsRefresher`
4. `BubblePhysicsTest`를 먼저 읽고 `BubblePhysics`
