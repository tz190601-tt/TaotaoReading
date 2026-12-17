package com.taotao.wanxiang.reader;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.TreeSet;

public final class LocalTextStore {

    private final File file;

    private final Map<Integer, Long> byteOffsetByChar;
    private final int totalChars;
    private final long totalBytes;

    private LocalTextStore(File file, Map<Integer, Long> map, int totalChars, long totalBytes) {
        this.file = file;
        this.byteOffsetByChar = map;
        this.totalChars = totalChars;
        this.totalBytes = totalBytes;
    }

    public int totalChars() { return totalChars; }

    public static LocalTextStore index(File file, int[] boundaries) throws IOException {
        TreeSet<Integer> wanted = new TreeSet<Integer>();
        wanted.add(0);
        if (boundaries != null) {
            for (int b : boundaries) {
                if (b > 0) wanted.add(b);
            }
        }
        Map<Integer, Long> map = new HashMap<Integer, Long>();

        java.util.List<Integer> wantedList = new java.util.ArrayList<Integer>(wanted);
        int wantedIdx = 0;
        long bytePos = 0;
        int charPos = 0;
        InputStream in = new FileInputStream(file);
        try {
            byte[] buf = new byte[65536];
            int carry = 0;
            int n;
            while ((n = in.read(buf, carry, buf.length - carry)) != -1) {
                int limit = carry + n;
                int i = 0;
                while (i < limit) {
                    int b0 = buf[i] & 0xFF;
                    int seqLen;
                    int codePoint;
                    if (b0 < 0x80) {
                        seqLen = 1;
                        codePoint = b0;
                    } else if ((b0 & 0xE0) == 0xC0) {
                        seqLen = 2;
                        codePoint = b0 & 0x1F;
                    } else if ((b0 & 0xF0) == 0xE0) {
                        seqLen = 3;
                        codePoint = b0 & 0x0F;
                    } else if ((b0 & 0xF8) == 0xF0) {
                        seqLen = 4;
                        codePoint = b0 & 0x07;
                    } else {

                        seqLen = 1;
                        codePoint = 0xFFFD;
                    }
                    if (i + seqLen > limit) {
                        break;
                    }
                    boolean valid = true;
                    for (int k = 1; k < seqLen; k++) {
                        int bx = buf[i + k] & 0xFF;
                        if ((bx & 0xC0) != 0x80) {
                            valid = false;
                            break;
                        }
                        codePoint = (codePoint << 6) | (bx & 0x3F);
                    }
                    if (!valid) {

                        seqLen = 1;
                        codePoint = 0xFFFD;
                    }
                    while (wantedIdx < wantedList.size()
                            && wantedList.get(wantedIdx) < charPos) {
                        wantedIdx++;
                    }
                    if (wantedIdx < wantedList.size()
                            && wantedList.get(wantedIdx) == charPos) {
                        map.put(charPos, bytePos);
                        wantedIdx++;
                    }
                    charPos += codePoint >= 0x10000 ? 2 : 1;
                    bytePos += seqLen;
                    i += seqLen;
                }
                carry = limit - i;
                if (carry > 0) {
                    System.arraycopy(buf, i, buf, 0, carry);
                }
            }

            if (carry > 0) {
                charPos += 1;
                bytePos += carry;
            }
        } finally {
            in.close();
        }
        map.put(0, 0L);
        map.put(charPos, bytePos);
        return new LocalTextStore(file, map, charPos, bytePos);
    }

    public String readSlice(int charStart, int charEnd) throws IOException {
        int s = Math.max(0, Math.min(charStart, totalChars));
        int e = charEnd <= 0 ? totalChars : Math.max(s, Math.min(charEnd, totalChars));
        if (e <= s) return "";
        Long startByte = byteOffsetByChar.get(s);
        Long endByte = byteOffsetByChar.get(e);
        if (startByte != null && endByte != null) {
            return decodeRange(startByte, endByte);
        }

        int anchorChar = 0;
        long anchorByte = 0;
        for (Map.Entry<Integer, Long> en : byteOffsetByChar.entrySet()) {
            int c = en.getKey();
            if (c <= s && c > anchorChar) {
                anchorChar = c;
                anchorByte = en.getValue();
            }
        }
        long readEndByte = endByte != null ? endByte : totalBytes;
        String text = decodeRange(anchorByte, readEndByte);
        int from = Math.min(s - anchorChar, text.length());
        int to = Math.min(from + (e - s), text.length());
        return text.substring(from, Math.max(from, to));
    }

    private String decodeRange(long fromByte, long toByte) throws IOException {
        long len = Math.max(0, toByte - fromByte);
        if (len == 0) return "";
        if (len > 64L * 1024 * 1024) {
            throw new IOException("本地书籍单章过大，当前设备内存不足以保证稳定打开");
        }
        byte[] data = new byte[(int) len];
        RandomAccessFile raf = new RandomAccessFile(file, "r");
        try {
            raf.seek(fromByte);
            raf.readFully(data);
        } finally {
            raf.close();
        }
        return new String(data, StandardCharsets.UTF_8);
    }
}
