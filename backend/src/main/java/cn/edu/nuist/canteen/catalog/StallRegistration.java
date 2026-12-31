package cn.edu.nuist.canteen.catalog;

import java.util.Objects;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
public class StallRegistration {
    private final JdbcClient jdbc;

    StallRegistration(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public long create(StallInput input) {
        var key = new GeneratedKeyHolder();
        int inserted = jdbc.sql("""
                INSERT INTO stalls (canteen_id, name, floor_number)
                SELECT id, ?, ? FROM canteens WHERE id = ?
                """).params(input.name(), input.floorNumber(), input.canteenId()).update(key, "id");
        if (inserted == 0) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "食堂不存在");
        return Objects.requireNonNull(key.getKey()).longValue();
    }

    public record StallInput(@NotNull @Positive Long canteenId, @NotBlank @Size(max = 80) String name,
                             @NotNull @Positive @Max(32767) Integer floorNumber) {
        public StallInput {
            if (name != null) name = name.strip();
        }
    }
}
