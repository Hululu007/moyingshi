package com.github.aiyingshi.osc.tv.db;

import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import androidx.sqlite.db.SupportSQLiteDatabase;

import com.github.aiyingshi.osc.tv.App;
import com.github.catvod.Init;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * AI影视数据库编号与上游错位一格：50=喜好 Want 表，51=WebDAV 同步元数据
 * （上游 50），52=收藏续播快照（上游 51）。本测试按 schemas/ 里咱们的
 * 50/51 两版结构建库，再用现行 AppDatabase 打开，验证迁移链
 * 50→51→52 与 51→52 都能走通且收藏进度从 History 回填。
 * 改编自上游 StableRoom51CompatibilityTest。
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Room52MigrationTest.TestApp.class)
public class Room52MigrationTest {
    public static class TestApp extends App {
        @Override public void onCreate() { Init.set(this); }
    }

    // Robolectric creates a new sandbox directory per test but can reuse the Room singleton.
    @Before @After public void resetRoom() throws Exception {
        Field instance = AppDatabase.class.getDeclaredField("instance");
        instance.setAccessible(true);
        AppDatabase previous = (AppDatabase) instance.get(null);
        if (previous != null) previous.close();
        instance.set(null, null);
    }

    @Test public void v51UpgradesTo52AndBackfillsFavoriteProgress() throws Exception {
        openPublishedDatabase(51);
    }

    @Test public void v50UpgradesThrough51To52WithoutLosingData() throws Exception {
        openPublishedDatabase(50);
    }

    private void openPublishedDatabase(int version) throws Exception {
        Path path = Path.of("schemas", AppDatabase.class.getName(), version + ".json");
        JSONObject schema = new JSONObject(Files.readString(path)).getJSONObject("database");
        assertEquals(version, schema.getInt("version"));
        try (SQLiteDatabase db = App.get().openOrCreateDatabase(AppDatabase.NAME, Context.MODE_PRIVATE, null)) {
            JSONArray tables = schema.getJSONArray("entities");
            for (int i = 0; i < tables.length(); i++) {
                JSONObject table = tables.getJSONObject(i);
                String name = table.getString("tableName");
                db.execSQL(table.getString("createSql").replace("${TABLE_NAME}", name));
                JSONArray indices = table.optJSONArray("indices");
                for (int j = 0; indices != null && j < indices.length(); j++) {
                    db.execSQL(indices.getJSONObject(j).getString("createSql").replace("${TABLE_NAME}", name));
                }
            }
            JSONArray setup = schema.getJSONArray("setupQueries");
            for (int i = 0; i < setup.length(); i++) db.execSQL(setup.getString(i));
            db.setVersion(version);
            assertEquals(version, db.getVersion());
            db.execSQL("INSERT INTO Config (id, type, time, name) VALUES (7, 0, 2, 'config')");
            db.execSQL("INSERT INTO Keep (`key`, cid, type, createTime) VALUES ('s@@@1', 7, 0, 3)");
            db.execSQL("INSERT INTO Want (`key`, createTime, cid) VALUES ('s@@@1@@@7', 4, 7)");
            db.execSQL("INSERT INTO History (`key`, cid, position, duration, createTime, revSort, revPlay, " +
                    "opening, ending, speed, scale, tmdbEpisodeNumber) " +
                    "VALUES (?, 7, 45000, 90000, 8, 0, 0, 0, 0, 1, 0, 5)",
                    new Object[]{"s@@@1" + AppDatabase.SYMBOL + 7});
        }

        SupportSQLiteDatabase opened = AppDatabase.get().getOpenHelper().getWritableDatabase();
        assertEquals(App.get().getDatabasePath(AppDatabase.NAME).getAbsolutePath(), opened.getPath());
        assertEquals(52, AppDatabase.VERSION);
        assertEquals(AppDatabase.VERSION, opened.getVersion());
        try (Cursor row = opened.query("SELECT k.position, k.episodeNumber, k.progressTime, h.position, c.name, " +
                "(SELECT COUNT(*) FROM Want), (SELECT COUNT(*) FROM HistoryDeletionEvent) " +
                "FROM Keep k JOIN History h ON k.cid=h.cid JOIN Config c ON c.id=k.cid")) {
            assertTrue(row.moveToFirst());
            assertEquals(45000, row.getLong(0));
            assertEquals(5, row.getInt(1));
            assertEquals(8, row.getLong(2));
            assertEquals(45000, row.getLong(3));
            assertEquals("config", row.getString(4));
            assertEquals(1, row.getInt(5));
            assertEquals(0, row.getInt(6));
        }
    }
}
