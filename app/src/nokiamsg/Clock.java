package nokiamsg;

import java.util.Calendar;
import java.util.Date;
import java.util.Hashtable;

/**
 * Local times without a Calendar for each message. The phone is only asked for
 * the distance to UTC, and the answer is kept for two weeks of dates at a time.
 */
final class Clock {
    private static final int DAY = 86400;
    private static final int BLOCK = 14 * DAY;
    private static final Hashtable OFFSETS = new Hashtable();   // Unix seconds, minutes

    private Clock() {
    }

    /** Time today, date otherwise. Takes Unix seconds. */
    static String when(long seconds) {
        return seconds == 0 ? "" : when(local(seconds), local(System.currentTimeMillis() / 1000));
    }

    /** The time of day, for the top bar. */
    static String now() {
        int minute = (int) (local(System.currentTimeMillis() / 1000) % DAY) / 60;
        return two(minute / 60) + ":" + two(minute % 60);
    }

    /** The same as when(), for two local times. */
    static String when(long t, long now) {
        int[] date = date(t / DAY);
        String day = two(date[2]) + "." + two(date[1]);
        if (date[0] != date(now / DAY)[0]) {
            return day + "." + date[0];
        }
        int minute = (int) (t % DAY) / 60;
        String clock = two(minute / 60) + ":" + two(minute % 60);
        return t / DAY == now / DAY ? clock : day + " " + clock;
    }

    /** Year, month and day for the days since 1.1.1970. */
    static int[] date(long days) {
        int z = (int) days + 719468;         // counts from 1 March of the year 0
        int era = z / 146097;
        int d = z % 146097;
        int y = (d - d / 1460 + d / 36524 - d / 146096) / 365;
        d -= 365 * y + y / 4 - y / 100;
        int m = (5 * d + 2) / 153;           // 0 = March
        return new int[] {y + era * 400 + (m > 9 ? 1 : 0), m > 9 ? m - 9 : m + 3, d - (153 * m + 2) / 5 + 1};
    }

    private static long local(long seconds) {
        long block = seconds / BLOCK;
        int before = ahead(block * BLOCK);
        // Summer time may start or end within this block, then ask for the hour itself.
        return seconds + 60 * (before == ahead((block + 1) * BLOCK) ? before
                : ahead(seconds / 3600 * 3600));
    }

    private static int ahead(long seconds) {
        Long key = new Long(seconds);
        Integer known = (Integer) OFFSETS.get(key);
        if (known == null) {
            known = new Integer(ask(seconds));
            OFFSETS.put(key, known);
        }
        return known.intValue();
    }

    /** Minutes that local time is ahead of UTC. */
    private static int ask(long seconds) {
        long began = Perf.now();
        Calendar c = Calendar.getInstance();
        c.setTime(new Date(seconds * 1000));
        int ahead = c.get(Calendar.HOUR_OF_DAY) * 60 + c.get(Calendar.MINUTE) - (int) (seconds % DAY) / 60;
        Perf.add(Perf.CLOCK, began);
        return ahead > 840 ? ahead - 1440 : ahead < -720 ? ahead + 1440 : ahead;
    }

    private static String two(int n) {
        return n < 10 ? "0" + n : String.valueOf(n);
    }
}
