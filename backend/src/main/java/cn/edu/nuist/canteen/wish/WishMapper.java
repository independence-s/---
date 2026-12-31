package cn.edu.nuist.canteen.wish;

import java.time.Instant;
import java.util.List;

import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
interface WishMapper {

    String COLUMNS = """
            SELECT w.id, w.stall_id, c.name AS canteen_name, s.floor_number, s.name AS stall_name,
                   w.dish_name, w.created_at, w.status, w.status_note, w.wall_title_key IS NOT NULL AS on_wall,
                   (SELECT COUNT(*) FROM dish_wish_votes v WHERE v.wish_id = w.id) AS votes,
            """;

    String TABLES = """
            FROM dish_wishes w JOIN stalls s ON s.id = w.stall_id
            JOIN canteens c ON c.id = s.canteen_id
            """;

    String DINER_FIELDS = """
            w.diner_id = #{dinerId} AS own, mine.wish_id IS NOT NULL AS voted,
            CASE WHEN w.diner_id = #{dinerId} OR w.publish_note THEN w.note END AS note
            """;
    String DINER_VOTE = "LEFT JOIN dish_wish_votes mine ON mine.wish_id = w.id AND mine.diner_id = #{dinerId} ";

    @Insert("""
            INSERT INTO dish_wishes (diner_id, stall_id, dish_name, note, wall_title_key, publish_note)
            SELECT #{dinerId}, id, #{dishName}, #{note,jdbcType=VARCHAR}, #{wallTitleKey,jdbcType=VARCHAR}, #{publishNote}
            FROM stalls WHERE id = #{stallId} AND archived_at IS NULL
            """)
    int insert(long dinerId, long stallId, String dishName, String note, String wallTitleKey, boolean publishNote);

    @Select(COLUMNS + DINER_FIELDS + TABLES + DINER_VOTE
            + "WHERE w.diner_id = #{dinerId} OR mine.wish_id IS NOT NULL ORDER BY w.id DESC")
    List<Wish> findByDiner(long dinerId);

    @Select(COLUMNS + DINER_FIELDS + TABLES + DINER_VOTE
            + "WHERE w.stall_id = #{stallId} AND s.archived_at IS NULL AND w.wall_title_key IS NOT NULL ORDER BY w.id DESC")
    List<Wish> findWall(long stallId, long dinerId);

    @Select(COLUMNS + "FALSE AS own, FALSE AS voted, w.note " + TABLES
            + "WHERE w.stall_id = #{stallId} ORDER BY w.id DESC")
    List<Wish> findByStall(long stallId);

    @Select("SELECT id FROM dish_wishes WHERE stall_id = #{stallId} AND active_wall_title_key = #{wallTitleKey}")
    long findActiveId(long stallId, String wallTitleKey);

    @Select("""
            SELECT w.status FROM dish_wishes w JOIN stalls s ON s.id = w.stall_id
            WHERE w.id = #{id} AND w.wall_title_key IS NOT NULL
              AND (#{support} = FALSE OR s.archived_at IS NULL)
            FOR UPDATE OF w FOR SHARE OF s
            """)
    WishStatus lockWallStatus(long id, boolean support);

    @Insert("""
            INSERT INTO dish_wish_votes (wish_id, diner_id) VALUES (#{id}, #{dinerId})
            ON DUPLICATE KEY UPDATE wish_id = dish_wish_votes.wish_id
            """)
    void addVote(long id, long dinerId);

    @Delete("DELETE FROM dish_wish_votes WHERE wish_id = #{id} AND diner_id = #{dinerId}")
    void removeVote(long id, long dinerId);

    @Select("SELECT status FROM dish_wishes WHERE id = #{id} AND stall_id = #{stallId}")
    WishStatus findStatusForStall(long id, long stallId);

    @Update("""
            UPDATE dish_wishes SET status = #{next}, status_note = #{note,jdbcType=VARCHAR}
            WHERE id = #{id} AND stall_id = #{stallId} AND status = #{previous}
            """)
    int updateStatus(long id, long stallId, WishStatus previous, WishStatus next, String note);

    record Wish(long id, long stallId, String canteenName, int floorNumber, String stallName,
                String dishName, Instant createdAt, WishStatus status, String statusNote,
                boolean onWall, long votes, boolean own, boolean voted, String note) {
    }
}
