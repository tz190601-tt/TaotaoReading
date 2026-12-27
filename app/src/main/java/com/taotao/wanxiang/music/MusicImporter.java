package com.taotao.wanxiang.music;

import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.provider.DocumentsContract;
import android.provider.OpenableColumns;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

public final class MusicImporter {

    public static final class ImportResult {
        public int addedOrUpdated;
        public int skipped;
        public int failed;
        public boolean cancelled;
        public final List<String> errors = new ArrayList<>();
    }

    public interface Progress {
        void onProgress(int done, int total);
    }

    private MusicImporter() {}

    public static boolean isAudioName(String name) {
        if (name == null) return false;
        String lower = name.toLowerCase(java.util.Locale.ROOT);
        return lower.endsWith(".mp3") || lower.endsWith(".m4a") || lower.endsWith(".aac")
                || lower.endsWith(".flac") || lower.endsWith(".wav") || lower.endsWith(".ogg")
                || lower.endsWith(".opus") || lower.endsWith(".amr") || lower.endsWith(".mid")
                || lower.endsWith(".midi");
    }

    public static void takePersistable(Context ctx, Uri uri, boolean tree) {
        try {
            int flags = Intent.FLAG_GRANT_READ_URI_PERMISSION;
            ctx.getContentResolver().takePersistableUriPermission(uri, flags);
        } catch (Exception ignored) {
        }
    }

    public static ImportResult importUris(Context ctx, List<Uri> uris,
                                          AtomicBoolean cancelled, Progress progress) {
        ImportResult result = new ImportResult();
        MusicDao dao = new MusicDao(ctx);
        List<MusicTrack> batch = new ArrayList<>();
        int done = 0;
        for (Uri uri : uris) {
            if (cancelled != null && cancelled.get()) {
                result.cancelled = true;
                break;
            }
            try {
                MusicTrack track = readTrack(ctx, uri);
                if (track == null) {
                    result.skipped++;
                } else {
                    batch.add(track);
                }
            } catch (Exception e) {
                result.failed++;
                if (result.errors.size() < 5) {
                    result.errors.add(displayName(ctx, uri) + " 读取失败");
                }
            }
            done++;
            if (progress != null) progress.onProgress(done, uris.size());
            if (batch.size() >= 50) {
                result.addedOrUpdated += dao.upsertTracks(batch);
                batch.clear();
            }
        }
        if (!batch.isEmpty()) {
            result.addedOrUpdated += dao.upsertTracks(batch);
        }
        return result;
    }

    public static ImportResult importTree(Context ctx, Uri treeUri,
                                          AtomicBoolean cancelled, Progress progress) {
        List<Uri> uris = new ArrayList<>();
        Map<String, String> sidecars = new HashMap<>();
        Map<String, String> audioKeys = new HashMap<>();
        Set<String> visited = new HashSet<>();
        try {
            String rootId = DocumentsContract.getTreeDocumentId(treeUri);
            collect(ctx, treeUri, rootId, uris, sidecars, audioKeys, visited,
                    cancelled, 0);
        } catch (Exception e) {
            ImportResult result = new ImportResult();
            result.failed = 1;
            result.errors.add("目录读取失败");
            return result;
        }
        ImportResult result = new ImportResult();
        MusicDao dao = new MusicDao(ctx);
        List<MusicTrack> batch = new ArrayList<>();
        int done = 0;
        for (Uri uri : uris) {
            if (cancelled != null && cancelled.get()) {
                result.cancelled = true;
                break;
            }
            try {
                MusicTrack track = readTrack(ctx, uri);
                if (track == null) {
                    result.skipped++;
                } else {
                    String key = audioKeys.get(uri.toString());
                    String lrc = key == null ? null : sidecars.get(key);
                    if (lrc != null) track.lyricsUri = lrc;
                    batch.add(track);
                }
            } catch (Exception e) {
                result.failed++;
                if (result.errors.size() < 5) {
                    result.errors.add(displayName(ctx, uri) + " 读取失败");
                }
            }
            done++;
            if (progress != null) progress.onProgress(done, uris.size());
            if (batch.size() >= 50) {
                result.addedOrUpdated += dao.upsertTracks(batch);
                batch.clear();
            }
        }
        if (!batch.isEmpty()) {
            result.addedOrUpdated += dao.upsertTracks(batch);
        }
        return result;
    }

    private static void collect(Context ctx, Uri treeUri, String documentId,
                                List<Uri> out, Map<String, String> sidecars,
                                Map<String, String> audioKeys,
                                Set<String> visited,
                                AtomicBoolean cancelled, int depth) {
        if (depth > 12 || (cancelled != null && cancelled.get())) return;
        if (!visited.add(documentId)) return;
        Uri childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(
                treeUri, documentId);
        ContentResolver resolver = ctx.getContentResolver();
        Cursor cursor = null;
        try {
            cursor = resolver.query(childrenUri, new String[]{
                    DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                    DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                    DocumentsContract.Document.COLUMN_MIME_TYPE}, null, null, null);
            if (cursor == null) return;
            while (cursor.moveToNext()) {
                if (cancelled != null && cancelled.get()) return;
                String childId = cursor.getString(0);
                String name = cursor.getString(1);
                String mime = cursor.getString(2);
                if (DocumentsContract.Document.MIME_TYPE_DIR.equals(mime)) {
                    collect(ctx, treeUri, childId, out, sidecars, audioKeys,
                            visited, cancelled, depth + 1);
                } else if (MusicLogic.isLrcName(name)) {
                    Uri docUri = DocumentsContract.buildDocumentUriUsingTree(
                            treeUri, childId);
                    sidecars.put(MusicLogic.sidecarKey(treeUri.getAuthority(),
                            documentId, name), docUri.toString());
                } else if ((mime != null && mime.startsWith("audio/"))
                        || isAudioName(name)) {
                    Uri docUri = DocumentsContract.buildDocumentUriUsingTree(
                            treeUri, childId);
                    out.add(docUri);
                    audioKeys.put(docUri.toString(), MusicLogic.sidecarKey(
                            treeUri.getAuthority(), documentId, name));
                }
            }
        } catch (Exception ignored) {
        } finally {
            if (cursor != null) cursor.close();
        }
    }


    public static ImportResult rescanLibrary(Context ctx,
                                             AtomicBoolean cancelled,
                                             Progress progress) {
        ImportResult result = new MusicImporter.ImportResult();
        MusicDao dao = new MusicDao(ctx);
        List<MusicTrack> locals = new ArrayList<>();
        for (MusicTrack t : dao.listTracks()) {
            if (!t.isOnline() && t.uri != null && !t.uri.isEmpty()) {
                locals.add(t);
            }
        }
        List<MusicTrack> batch = new ArrayList<>();
        int done = 0;
        for (MusicTrack old : locals) {
            if (cancelled != null && cancelled.get()) {
                result.cancelled = true;
                break;
            }
            try {
                Uri uri = Uri.parse(old.uri);
                java.io.InputStream probe =
                        ctx.getContentResolver().openInputStream(uri);
                if (probe == null) {
                    result.failed++;
                } else {
                    probe.close();
                    MusicTrack fresh = readTrack(ctx, uri);
                    if (fresh == null) {
                        result.skipped++;
                    } else {
                        batch.add(MusicLogic.mergeRescan(old, fresh));
                    }
                }
            } catch (Exception e) {
                result.failed++;
                if (result.errors.size() < 5) {
                    result.errors.add(old.displayTitle() + " 读取失败");
                }
            }
            done++;
            if (progress != null) progress.onProgress(done, locals.size());
            if (batch.size() >= 50) {
                result.addedOrUpdated += dao.updateRescannedTracks(batch);
                batch.clear();
            }
        }
        if (!batch.isEmpty()) {
            result.addedOrUpdated += dao.updateRescannedTracks(batch);
        }
        return result;
    }

    public static String readLyricsText(Context ctx, String uriText) {
        if (uriText == null || uriText.isEmpty()) return "";
        java.io.InputStream in = null;
        try {
            in = ctx.getContentResolver().openInputStream(Uri.parse(uriText));
            if (in == null) return "";
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int read;
            while ((read = in.read(buffer)) > 0) {
                out.write(buffer, 0, read);
                if (out.size() > 2 * 1024 * 1024) break;
            }
            byte[] bytes = out.toByteArray();
            String utf8 = new String(bytes, java.nio.charset.StandardCharsets.UTF_8);
            if (utf8.indexOf('\uFFFD') >= 0) {
                try {
                    return new String(bytes, "GB18030");
                } catch (Exception ignored) {
                }
            }
            return utf8;
        } catch (Exception e) {
            return "";
        } finally {
            if (in != null) {
                try {
                    in.close();
                } catch (Exception ignored) {
                }
            }
        }
    }

    public static MusicTrack readTrack(Context ctx, Uri uri) {
        String name = displayName(ctx, uri);
        String mime = ctx.getContentResolver().getType(uri);
        if (!isAudioName(name) && (mime == null || !mime.startsWith("audio/"))) {
            return null;
        }
        MusicTrack track = new MusicTrack();
        track.kind = MusicTrack.KIND_LOCAL;
        track.uri = uri.toString();
        String provider = uri.getAuthority();
        String documentId = null;
        try {
            documentId = DocumentsContract.getDocumentId(uri);
        } catch (Exception ignored) {
        }
        track.sourceKey = MusicLogic.localSourceKey(provider, documentId, track.uri);
        track.title = stripExtension(name);
        track.artist = "";
        track.album = "";
        MediaMetadataRetriever retriever = new MediaMetadataRetriever();
        try {
            retriever.setDataSource(ctx, uri);
            String title = retriever.extractMetadata(
                    MediaMetadataRetriever.METADATA_KEY_TITLE);
            String artist = retriever.extractMetadata(
                    MediaMetadataRetriever.METADATA_KEY_ARTIST);
            String album = retriever.extractMetadata(
                    MediaMetadataRetriever.METADATA_KEY_ALBUM);
            String duration = retriever.extractMetadata(
                    MediaMetadataRetriever.METADATA_KEY_DURATION);
            if (title != null && !title.trim().isEmpty()) {
                track.title = MusicLogic.cleanTag(title);
            }
            if (artist != null) track.artist = MusicLogic.cleanTag(artist);
            if (album != null) track.album = MusicLogic.cleanTag(album);
            if (duration != null) {
                try {
                    track.durationMs = Long.parseLong(duration);
                } catch (NumberFormatException ignored) {
                }
            }
        } catch (Exception e) {
            if (track.title.isEmpty()) throw e;
        } finally {
            try {
                retriever.release();
            } catch (Exception ignored) {
            }
        }
        PlaybackFx.ReplayGain rg = readReplayGain(ctx, uri);
        track.rgPresent = rg.present;
        track.rgGainDb = rg.gainDb;
        track.rgPeak = rg.peak;
        track.available = true;
        return track;
    }

    public static PlaybackFx.ReplayGain readReplayGain(Context ctx, Uri uri) {
        java.io.InputStream in = null;
        try {
            in = ctx.getContentResolver().openInputStream(uri);
            if (in == null) return new PlaybackFx.ReplayGain();
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            byte[] buffer = new byte[65536];
            int read;
            while ((read = in.read(buffer)) > 0) {
                out.write(buffer, 0, read);
                if (out.size() >= 2 * 1024 * 1024) break;
            }
            return PlaybackFx.parseReplayGain(out.toByteArray());
        } catch (Exception e) {
            return new PlaybackFx.ReplayGain();
        } finally {
            if (in != null) {
                try {
                    in.close();
                } catch (Exception ignored) {
                }
            }
        }
    }

    public static String displayName(Context ctx, Uri uri) {
        Cursor cursor = null;
        try {
            cursor = ctx.getContentResolver().query(uri,
                    new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null);
            if (cursor != null && cursor.moveToFirst()) {
                String name = cursor.getString(0);
                if (name != null && !name.isEmpty()) return name;
            }
        } catch (Exception ignored) {
        } finally {
            if (cursor != null) cursor.close();
        }
        String segment = uri.getLastPathSegment();
        return segment == null ? "未知歌曲" : segment;
    }

    public static String stripExtension(String name) {
        if (name == null) return "";
        int dot = name.lastIndexOf('.');
        if (dot > 0 && isAudioName(name)) return name.substring(0, dot);
        return name;
    }
}
