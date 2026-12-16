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
     * 하이라이트를 본문의 문단과 위치 대신 인용문과 앞뒤 문맥으로 저장한다. 이미 있던 하이라이트는 문장만
     * 옮긴다. 문맥이 비어 있으면 원문에서 처음 나오는 자리에 칠한다.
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
     * 기사에 마지막으로 읽은 시각을 추가한다. 이미 읽은 기사는 정확한 시각을 모르니 받아온 시각으로 채운다.
     */
    static final Migration MIGRATION_2_3 = new Migration(2, 3) {
        @Override
        public void migrate(@NonNull SupportSQLiteDatabase db) {
            db.execSQL("ALTER TABLE `articles` ADD COLUMN `readAt` INTEGER NOT NULL DEFAULT 0");
            db.execSQL("UPDATE `articles` SET `readAt` = `insertedAt` WHERE `isRead` = 1");
        }
    };

    /**
     * '인공', '지능'처럼 쪼개진 키워드로 만든 경량 요약을 지운다. 앱이 새 방식으로 다시 요약한다.
     */
    static final Migration MIGRATION_9_10 = new Migration(9, 10) {
        @Override
        public void migrate(@NonNull SupportSQLiteDatabase db) {
            db.execSQL("DELETE FROM `summaries` WHERE `engine` = 'LIGHTWEIGHT'");
        }
    };

    /** 사용자가 떼어 놓은 버블 쌍을 기억한다. */
    static final Migration MIGRATION_8_9 = new Migration(8, 9) {
        @Override
        public void migrate(@NonNull SupportSQLiteDatabase db) {
            db.execSQL("ALTER TABLE `user_links` ADD COLUMN `blocked` INTEGER NOT NULL DEFAULT 0");
        }
    };

    /** 한 번 정한 버블 제목을 저장한다. 켤 때마다 이름이 바뀌지 않게 하려는 것이다. */
    static final Migration MIGRATION_7_8 = new Migration(7, 8) {
        @Override
        public void migrate(@NonNull SupportSQLiteDatabase db) {
            db.execSQL("CREATE TABLE IF NOT EXISTS `map_labels` (`articleId` TEXT NOT NULL, `label` TEXT NOT NULL, "
                    + "PRIMARY KEY(`articleId`))");
        }
    };

    /** 사용자가 직접 묶은 버블 쌍을 기억한다. */
    static final Migration MIGRATION_6_7 = new Migration(6, 7) {
        @Override
        public void migrate(@NonNull SupportSQLiteDatabase db) {
            db.execSQL("CREATE TABLE IF NOT EXISTS `user_links` (`a` TEXT NOT NULL, `b` TEXT NOT NULL, "
                    + "`createdAt` INTEGER NOT NULL, PRIMARY KEY(`a`, `b`))");
        }
    };

    /** 하이라이트 없이 '버블에 추가'한 기사를 기억한다. */
    static final Migration MIGRATION_5_6 = new Migration(5, 6) {
        @Override
        public void migrate(@NonNull SupportSQLiteDatabase db) {
            db.execSQL("ALTER TABLE `articles` ADD COLUMN `pinnedAt` INTEGER NOT NULL DEFAULT 0");
        }
    };

    /**
     * TF-IDF로 만든 경량 요약을 지운다. "개가", "조회하" 같은 엉뚱한 키워드가 들어 있다. 앱이 다시 요약한다.
     */
    static final Migration MIGRATION_4_5 = new Migration(4, 5) {
        @Override
        public void migrate(@NonNull SupportSQLiteDatabase db) {
            db.execSQL("DELETE FROM `summaries` WHERE `engine` = 'LIGHTWEIGHT'");
        }
    };

    /** 임베딩을 저장하는 테이블을 추가한다. */
    static final Migration MIGRATION_3_4 = new Migration(3, 4) {
        @Override
        public void migrate(@NonNull SupportSQLiteDatabase db) {
            db.execSQL("CREATE TABLE IF NOT EXISTS `embeddings` (`textKey` TEXT NOT NULL, `vector` BLOB NOT NULL, "
                    + "`createdAt` INTEGER NOT NULL, PRIMARY KEY(`textKey`))");
        }
    };
}
