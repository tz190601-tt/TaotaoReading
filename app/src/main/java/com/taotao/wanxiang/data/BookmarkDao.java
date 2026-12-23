package com.taotao.wanxiang.data;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import java.util.ArrayList;
import java.util.List;

public class BookmarkDao {

    private final DbHelper helper;

    public BookmarkDao(Context ctx) {
        helper = DbHelper.shared(ctx);
    }

    private SQLiteDatabase db() {
        return helper.getWritableDatabase();
    }

    public long insert(Bookmark b) {
        long now = System.currentTimeMillis();
        if (b.createTime <= 0) b.createTime = now;
        b.updateTime = now;
        long id = db().insert("bookmarks", null, values(b));
        b.id = id;
        return id;
    }

    public boolean exists(long bookId, int kind, int chapterIndex, int offset) {
        Cursor c = null;
        try {
            c = db().rawQuery("SELECT id FROM bookmarks WHERE book_id=?"
                            + " AND kind=? AND chapter_index=? AND char_offset=?"
                            + " LIMIT 1",
                    new String[]{String.valueOf(bookId), String.valueOf(kind),
                            String.valueOf(chapterIndex), String.valueOf(offset)});
            return c.moveToFirst();
        } finally {
            if (c != null) c.close();
        }
    }

    public List<Bookmark> listByBook(long bookId) {
        List<Bookmark> out = new ArrayList<Bookmark>();
        Cursor c = null;
        try {
            c = db().rawQuery("SELECT id,book_id,chapter_index,char_offset,"
                            + "end_offset,kind,chapter_title,excerpt,note,anchor,"
                            + "create_time,update_time FROM bookmarks"
                            + " WHERE book_id=?"
                            + " ORDER BY chapter_index,char_offset,kind,create_time",
                    new String[]{String.valueOf(bookId)});
            while (c.moveToNext()) {
                Bookmark b = new Bookmark();
                b.id = c.getLong(0);
                b.bookId = c.getLong(1);
                b.chapterIndex = c.getInt(2);
                b.charOffset = c.getInt(3);
                b.endOffset = c.getInt(4);
                b.kind = c.getInt(5);
                b.chapterTitle = c.getString(6);
                b.excerpt = c.getString(7);
                b.note = c.getString(8);
                b.anchor = c.getString(9);
                b.createTime = c.getLong(10);
                b.updateTime = c.getLong(11);
                out.add(b);
            }
        } finally {
            if (c != null) c.close();
        }
        return out;
    }

    public boolean updateNote(long id, String note) {
        ContentValues v = new ContentValues();
        v.put("note", BookmarkLogic.clean(note, BookmarkLogic.NOTE_MAX));
        v.put("update_time", System.currentTimeMillis());
        return db().update("bookmarks", v, "id=?",
                new String[]{String.valueOf(id)}) > 0;
    }

    public boolean delete(long id) {
        return db().delete("bookmarks", "id=?",
                new String[]{String.valueOf(id)}) > 0;
    }

    public int deleteByBook(long bookId) {
        return db().delete("bookmarks", "book_id=?",
                new String[]{String.valueOf(bookId)});
    }

    private static ContentValues values(Bookmark b) {
        ContentValues v = new ContentValues();
        v.put("book_id", b.bookId);
        v.put("chapter_index", Math.max(0, b.chapterIndex));
        v.put("char_offset", Math.max(0, b.charOffset));
        v.put("end_offset", Math.max(0, b.endOffset));
        v.put("kind", b.kind == Bookmark.KIND_HIGHLIGHT
                ? Bookmark.KIND_HIGHLIGHT : Bookmark.KIND_BOOKMARK);
        v.put("chapter_title", BookmarkLogic.clean(b.chapterTitle, 200));
        v.put("excerpt", BookmarkLogic.clean(b.excerpt,
                b.isHighlight() ? BookmarkLogic.HIGHLIGHT_MAX
                        : BookmarkLogic.EXCERPT_MAX));
        v.put("note", BookmarkLogic.clean(b.note, BookmarkLogic.NOTE_MAX));
        v.put("anchor", BookmarkLogic.clean(b.anchor, 500));
        v.put("create_time", b.createTime);
        v.put("update_time", b.updateTime);
        return v;
    }
}
