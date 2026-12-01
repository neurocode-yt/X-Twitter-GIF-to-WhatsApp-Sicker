package com.loopcut.stickers;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;

final class Mp4Compatibility {
    private static final int[] COMPOSITION_TABLE_PATH = {
            0x6d6f6f76, // moov
            0x7472616b, // trak
            0x6d646961, // mdia
            0x6d696e66, // minf
            0x7374626c, // stbl
            0x63747473  // ctts
    };
    private static final int MAX_BOXES = 10_000;

    private Mp4Compatibility() {}

    static void normalizeCompositionTimeFlags(File video) throws IOException {
        try (RandomAccessFile input = new RandomAccessFile(video, "rw")) {
            walk(input, 0, input.length(), 0, new int[]{MAX_BOXES});
        }
    }

    private static void walk(RandomAccessFile input, long start, long end, int depth, int[] remaining)
            throws IOException {
        long offset = start;
        while (end - offset >= 8 && remaining[0] > 0) {
            remaining[0]--;
            input.seek(offset);
            long size = Integer.toUnsignedLong(input.readInt());
            int type = input.readInt();
            int header = 8;
            if (size == 1) {
                if (end - offset < 16) return;
                size = input.readLong();
                header = 16;
            } else if (size == 0) {
                size = end - offset;
            }
            if (size < header || size > end - offset) return;

            if (type == COMPOSITION_TABLE_PATH[depth]) {
                long payload = offset + header;
                if (depth == COMPOSITION_TABLE_PATH.length - 1) {
                    normalizeTable(input, payload, size - header);
                } else {
                    walk(input, payload, offset + size, depth + 1, remaining);
                }
            }
            offset += size;
        }
    }

    private static void normalizeTable(RandomAccessFile input, long payload, long length) throws IOException {
        if (length < 8) return;
        input.seek(payload);
        int versionAndFlags = input.readInt();
        long entries = Integer.toUnsignedLong(input.readInt());
        if (length != 8 + 8 * entries) return;

        // Some X clips set reserved bit 0. Android rejects the table even when its entries are valid.
        if (versionAndFlags == 1 || versionAndFlags == 0x01000001) {
            input.seek(payload + 3);
            input.writeByte(0);
        }
    }
}
