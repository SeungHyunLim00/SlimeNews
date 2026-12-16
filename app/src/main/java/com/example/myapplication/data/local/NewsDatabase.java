package com.example.myapplication.data.local;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.room.Database;
import androidx.room.Room;
import androidx.room.RoomDatabase;
import androidx.room.TypeConverters;
import androidx.room.migration.Migration;
import androidx.sqlite.db.SupportSQLiteDatabase;

/**
 * 앱의 유일한 DB.
 *
 * <p>Entity의 컬럼을 하나라도 바꾸면 version을 올리고 아래에 Migration을 추가해야 한다. 빠뜨리면
 * 이미 앱을 쓰던 사람은 켜자마자 앱이 죽는다.
 */
@Database(
        entities = {ArticleEntity.class, HighlightEntity.class, SummaryEntity.class, EmbeddingEntity.class, UserLinkEntity.class,
                MapLabelEntity.class},
        version = 10,
        exportSchema = false)
@TypeConverters(Converters.class)
public abstract class NewsDatabase extends RoomDatabase {

    public abstract ArticleDao articleDao();

    public abstract ScrapDao scrapDao();

    public abstract BubbleDao bubbleDao();

    public abstract EmbeddingDao embeddingDao();

    private static volatile NewsDatabase instance;

    /** 앱 전체에서 DB 하나만 쓴다 (싱글턴) */
    public static NewsDatabase get(Context context) {
        if (instance == null) {
            synchronized (NewsDatabase.class) {
                if (instance == null) {
                    instance = Room.databaseBuilder(context.getApplicationContext(), NewsDatabase.class, "news.db")
                            .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9, MIGRATION_9_10)
                            .build();
                }
            }
        }
        return instance;
    }

    /**
     * v1 → v2: 하이라이트를 '앱에 저장한 본문의 문단·위치' 대신 '원문 페이지의 인용문 + 앞뒤 문맥'으로 바꾼다.
     * 기존 하이라이트는 문장만 옮기고 문맥은 비워 둔다 (원문 페이지에서 첫 번째로 일치하는 위치에 복원).
     */
    static final Migration MIGRATION_1_2 = new Migration(1, 2) {
        @Override
        public void migrate(@NonNull SupportSQLiteDatabase db) {
            db.execSQL("CREATE TABLE IF NOT EXISTS `highlights_new` ("
                    + "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `articleId` TEXT NOT NULL, "
                    + "`text` TEXT NOT NULL, `prefix` TEXT NOT NULL, `suffix` TEXT NOT NULL, "
                    + "`color` TEXT NOT NULL, `createdAt` INTEGER NOT NULL)");
            db.execSQL("INSERT INTO `highlights_new` (`id`, `articleId`, `text`, `prefix`, `suffix`, `color`, `createdAt`) "
                    + "SELECT `id`, `articleId`, `text`, '', '', `color`, `createdAt` FROM `highlights`");
            db.execSQL("DROP TABLE `highlights`");
            db.execSQL("ALTER TABLE `highlights_new` RENAME TO `highlights`");
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_highlights_articleId` ON `highlights` (`articleId`)");
        }
    };

    /**
     * v2 → v3: 기사에 '마지막으로 읽은 시각(readAt)'을 추가한다 (버블 지도의 오늘/이번 주 필터용).
     * 이미 읽은 기사는 정확한 시각을 모르므로 받아온 시각(insertedAt)으로 채운다.
     */
    static final Migration MIGRATION_2_3 = new Migration(2, 3) {
        @Override
        public void migrate(@NonNull SupportSQLiteDatabase db) {
            db.execSQL("ALTER TABLE `articles` ADD COLUMN `readAt` INTEGER NOT NULL DEFAULT 0");
            db.execSQL("UPDATE `articles` SET `readAt` = `insertedAt` WHERE `isRead` = 1");
        }
    };

    /**
     * v9 → v10: '인공', '지능' 처럼 쪼개진 키워드로 만든 경량 요약을 지운다.
     * (형태소 분석이 붙은 명사를 합친 말로 고르도록 바뀌었다. 앱이 자동으로 다시 요약한다)
     */
    static final Migration MIGRATION_9_10 = new Migration(9, 10) {
        @Override
        public void migrate(@NonNull SupportSQLiteDatabase db) {
            db.execSQL("DELETE FROM `summaries` WHERE `engine` = 'LIGHTWEIGHT'");
        }
    };

    /** v8 → v9: 사용자가 떼어 놓은 버블 쌍 ('잇지 않기') */
    static final Migration MIGRATION_8_9 = new Migration(8, 9) {
        @Override
        public void migrate(@NonNull SupportSQLiteDatabase db) {
            db.execSQL("ALTER TABLE `user_links` ADD COLUMN `blocked` INTEGER NOT NULL DEFAULT 0");
        }
    };

    /** v7 → v8: 한 번 정한 버블 제목 (이름이 왔다 갔다 하지 않게) */
    static final Migration MIGRATION_7_8 = new Migration(7, 8) {
        @Override
        public void migrate(@NonNull SupportSQLiteDatabase db) {
            db.execSQL("CREATE TABLE IF NOT EXISTS `map_labels` (`articleId` TEXT NOT NULL, `label` TEXT NOT NULL, "
                    + "PRIMARY KEY(`articleId`))");
        }
    };

    /** v6 → v7: 사용자가 직접 묶은 버블 쌍 */
    static final Migration MIGRATION_6_7 = new Migration(6, 7) {
        @Override
        public void migrate(@NonNull SupportSQLiteDatabase db) {
            db.execSQL("CREATE TABLE IF NOT EXISTS `user_links` (`a` TEXT NOT NULL, `b` TEXT NOT NULL, "
                    + "`createdAt` INTEGER NOT NULL, PRIMARY KEY(`a`, `b`))");
        }
    };

    /** v5 → v6: 하이라이트 없이 '버블에 추가'한 기사를 기억하는 pinnedAt */
    static final Migration MIGRATION_5_6 = new Migration(5, 6) {
        @Override
        public void migrate(@NonNull SupportSQLiteDatabase db) {
            db.execSQL("ALTER TABLE `articles` ADD COLUMN `pinnedAt` INTEGER NOT NULL DEFAULT 0");
        }
    };

    /**
     * v4 → v5: 예전 TF-IDF 방식으로 만든 경량 요약을 지운다.
     * (키워드가 "개가", "조회하" 처럼 부정확했다. 앱이 형태소 분석 + 임베딩으로 자동 요약을 다시 만든다)
     */
    static final Migration MIGRATION_4_5 = new Migration(4, 5) {
        @Override
        public void migrate(@NonNull SupportSQLiteDatabase db) {
            db.execSQL("DELETE FROM `summaries` WHERE `engine` = 'LIGHTWEIGHT'");
        }
    };

    /** v3 → v4: 임베딩(문장·단어 벡터) 보관 테이블 추가 */
    static final Migration MIGRATION_3_4 = new Migration(3, 4) {
        @Override
        public void migrate(@NonNull SupportSQLiteDatabase db) {
            db.execSQL("CREATE TABLE IF NOT EXISTS `embeddings` (`textKey` TEXT NOT NULL, `vector` BLOB NOT NULL, "
                    + "`createdAt` INTEGER NOT NULL, PRIMARY KEY(`textKey`))");
        }
    };
}
