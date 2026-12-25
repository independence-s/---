package cn.edu.nuist.canteen.wish;

import java.time.Instant;
import java.util.List;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;

@Mapper
interface WishMapper {

    String WISHES = """
            SELECT w.id, c.name AS canteen_name, s.floor_number, s.name AS stall_name,
                   w.dish_name, w.note, w.created_at
            FROM dish_wishes w JOIN stalls s ON s.id = w.stall_id
            JOIN canteens c ON c.id = s.canteen_id
            """;

    @Insert("""
            INSERT INTO dish_wishes (diner_id, stall_id, dish_name, note)
            SELECT #{dinerId}, id, #{dishName}, #{note,jdbcType=VARCHAR}
            FROM stalls WHERE id = #{stallId}
            """)
    int insert(long dinerId, long stallId, String dishName, String note);

    @Select(WISHES + "WHERE w.diner_id = #{dinerId} ORDER BY w.id DESC")
    List<Wish> findByDiner(long dinerId);

    @Select(WISHES + "WHERE w.stall_id = #{stallId} ORDER BY w.id DESC")
    List<Wish> findByStall(long stallId);

    record Wish(long id, String canteenName, int floorNumber, String stallName,
                String dishName, String note, Instant createdAt) {
    }
}
