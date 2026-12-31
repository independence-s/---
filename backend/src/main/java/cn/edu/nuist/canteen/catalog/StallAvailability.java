package cn.edu.nuist.canteen.catalog;

public final class StallAvailability {
    public static final String ENABLED_STAFF = """
            SELECT 1 FROM accounts staff
            WHERE staff.stall_id = s.id AND staff.role = 'STAFF' AND staff.enabled = TRUE
            """;

    private StallAvailability() {
    }
}
