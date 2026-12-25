package cn.edu.nuist.canteen.catalog;

import java.time.LocalDate;
import java.time.ZoneId;

public final class BusinessDay {
    private static final ZoneId CAMPUS_TIME_ZONE = ZoneId.of("Asia/Shanghai");

    private BusinessDay() {
    }

    public static LocalDate today() {
        return LocalDate.now(CAMPUS_TIME_ZONE);
    }
}
