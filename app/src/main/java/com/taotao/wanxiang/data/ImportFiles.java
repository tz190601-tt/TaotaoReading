package com.taotao.wanxiang.data;

import android.content.Context;

import com.taotao.wanxiang.util.App;

import java.io.File;
import java.io.FileOutputStream;
import java.security.SecureRandom;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public final class ImportFiles {

    static final String TEMP_SUFFIX = ".tmp";

    private static final SecureRandom RANDOM = new SecureRandom();

    private ImportFiles() {
    }

    static String newToken() {
        byte[] raw = new byte[6];
        RANDOM.nextBytes(raw);
        StringBuilder sb = new StringBuilder();
        sb.append(System.currentTimeMillis());
        sb.append('_');
        for (byte b : raw) {
            String hex = Integer.toHexString(b & 0xFF);
            if (hex.length() < 2) {
                sb.append('0');
            }
            sb.append(hex);
        }
        return sb.toString();
    }

    static File tempFor(File finalFile) {
        return new File(finalFile.getParentFile(), finalFile.getName() + TEMP_SUFFIX);
    }

    static String finalNameForTemp(String tempName) {
        if (tempName == null || !tempName.endsWith(TEMP_SUFFIX)) {
            return null;
        }
        return tempName.substring(0, tempName.length() - TEMP_SUFFIX.length());
    }

    static void writeTemp(File finalFile, byte[] data) throws Exception {
        File dir = finalFile.getParentFile();
        if (dir != null && !dir.exists() && !dir.mkdirs()) {
            throw new Exception("无法创建目录: " + dir);
        }
        File temp = tempFor(finalFile);
        FileOutputStream fos = new FileOutputStream(temp);
        try {
            fos.write(data);
            fos.flush();
            fos.getFD().sync();
        } finally {
            fos.close();
        }
    }

    static boolean commit(File finalFile) {
        File temp = tempFor(finalFile);
        if (!temp.isFile()) {
            return finalFile.isFile();
        }
        if (finalFile.exists()) {
            finalFile.delete();
        }
        return temp.renameTo(finalFile);
    }

    static void discard(File finalFile) {
        try {
            File temp = tempFor(finalFile);
            if (temp.exists()) {
                temp.delete();
            }
        } catch (Exception ignored) {

        }
        try {
            if (finalFile.exists()) {
                finalFile.delete();
            }
        } catch (Exception ignored) {

        }
    }

    public static void reconcileAsync(final Context ctx) {
        App.io().execute(new Runnable() {
            @Override public void run() {
                try {
                    reconcile(ctx.getApplicationContext());
                } catch (Throwable ignored) {

                }
            }
        });
    }

    static void reconcile(Context app) {
        BookDao dao = new BookDao(app);
        List<Book> all = dao.listAll();
        Set<String> referenced = new HashSet<String>();
        for (Book b : all) {
            if (b.localPath != null && !b.localPath.isEmpty()) {
                referenced.add(new File(b.localPath).getAbsolutePath());
            }
            String coverPath = coverFilePath(b.coverUrl);
            if (coverPath != null) {
                referenced.add(new File(coverPath).getAbsolutePath());
            }
        }

        File booksDir = new File(app.getFilesDir(), "books");
        File coversDir = new File(app.getFilesDir(), "covers");
        reconcileDir(booksDir, referenced);
        reconcileDir(coversDir, referenced);

        for (Book b : all) {
            if (b.type != 0) {
                continue;
            }
            boolean ghost = b.localPath == null || b.localPath.isEmpty()
                    || !new File(b.localPath).isFile();
            if (ghost) {
                dao.delete(b.id);
            }
        }
    }

    static void reconcileDir(File dir, Set<String> referencedPaths) {
        if (dir == null || !dir.isDirectory()) {
            return;
        }
        File[] files = dir.listFiles();
        if (files == null) {
            return;
        }
        for (File f : files) {
            if (f == null || !f.isFile()) {
                continue;
            }
            String finalName = finalNameForTemp(f.getName());
            if (finalName != null) {
                File finalFile = new File(dir, finalName);
                String finalPath = finalFile.getAbsolutePath();
                if (referencedPaths.contains(finalPath) && !finalFile.exists()) {
                    f.renameTo(finalFile);
                } else {
                    f.delete();
                }
            } else if (!referencedPaths.contains(f.getAbsolutePath())) {
                f.delete();
            }
        }
    }

    static String coverFilePath(String coverUrl) {
        if (coverUrl == null || !coverUrl.startsWith("file://")) {
            return null;
        }
        String path = coverUrl.substring("file://".length());
        return path.isEmpty() ? null : path;
    }
}
