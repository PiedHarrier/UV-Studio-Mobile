package ro.reflex.uvstudio;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.zip.CRC32;

/**
 * UV Studio v4.0.0 app pool for the UV-K1 / UV-K5 V3 (header version 2): 96
 * slots and 192 pages of 4 KiB. An app is its header page (slot n = page n)
 * plus the pages listed by its page map.
 */
final class AppPool {
    static final int PAGES = 192;
    static final int SLOTS = 96;
    static final int PAGE = 0x1000;
    static final int MAP_OFFSET = 0x64;
    static final int MAP_MAX = 64;
    static final int API_LEVEL = 5;
    static final int FLAG_PAGED = 0x1000;
    static final int FLAG_BIG_SLOT = 0x2000;
    static final int FLAG_LOG_MASK = 0x00F0;

    private AppPool() { }

    static int sectors(int bytes) {
        return (Math.max(0, bytes) + PAGE - 1) / PAGE;
    }

    /** Pages taken past the header page. */
    static int pagesNeeded(int codeSize, int assetSize, int flags) {
        return sectors(codeSize) + sectors(assetSize - Radio.APP_ASSET_MAX)
                + ((flags & FLAG_LOG_MASK) >> 4);
    }

    /**
     * Returns the image as a pool app. A non-paged version 1 app of 4 KiB or
     * less is converted on a copy; a paged one has to be rebuilt.
     */
    static byte[] toPoolImage(byte[] app) {
        int version = UvProtocol.u16(app, 4);
        if (version == 2) return app;
        int flags = UvProtocol.u16(app, 18);
        if (version != 1 || (flags & FLAG_PAGED) != 0
                || UvProtocol.u32(app, 8) > Radio.APP_CODE_MAX) return null;
        int converted = flags & ~(FLAG_BIG_SLOT | FLAG_LOG_MASK);
        if ((flags & FLAG_BIG_SLOT) != 0) converted |= 2 << 4;
        byte[] out = app.clone();
        UvProtocol.putU16(out, 4, 2);
        UvProtocol.putU16(out, 18, converted);
        return out;
    }

    /** app_map_t: crc16 (low half of CRC32), count, reserved, page numbers. */
    static byte[] mapBytes(int[] pages) {
        byte[] map = new byte[4 + 2 * pages.length];
        map[2] = (byte) pages.length;
        for (int i = 0; i < pages.length; i++) UvProtocol.putU16(map, 4 + 2 * i, pages[i]);
        UvProtocol.putU16(map, 0, crc16(map, 2, map.length - 2));
        return map;
    }

    /** Page list of a map read from the radio, or null when it is not valid. */
    static int[] parseMap(byte[] map, int slot) {
        int count = map[2] & 0xFF;
        if (count > MAP_MAX || crc16(map, 2, 2 + 2 * count) != UvProtocol.u16(map, 0)) return null;
        int[] pages = new int[count];
        for (int i = 0; i < count; i++) {
            pages[i] = UvProtocol.u16(map, 4 + 2 * i);
            if (pages[i] >= PAGES || pages[i] == slot) return null;
        }
        return pages;
    }

    /** Free pages in the order UV Studio takes them, or null if too few. */
    static int[] choose(Set<Integer> taken, int slot, int count) {
        List<Integer> order = new ArrayList<>();
        for (int page = SLOTS; page < PAGES; page++) order.add(page);
        for (int page = SLOTS - 1; page >= 0; page--) order.add(page);
        int[] chosen = new int[count];
        int n = 0;
        for (int page : order) {
            if (n == count) break;
            if (page != slot && !taken.contains(page)) chosen[n++] = page;
        }
        return n == count ? chosen : null;
    }

    private static int crc16(byte[] data, int offset, int length) {
        CRC32 crc = new CRC32();
        crc.update(data, offset, length);
        return (int) (crc.getValue() & 0xFFFF);
    }
}
