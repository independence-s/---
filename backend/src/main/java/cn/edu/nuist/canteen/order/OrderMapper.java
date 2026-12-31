package cn.edu.nuist.canteen.order;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import cn.edu.nuist.canteen.catalog.StallAvailability;
import cn.edu.nuist.canteen.order.Orders.DishQuote;
import cn.edu.nuist.canteen.order.Orders.Line;
import cn.edu.nuist.canteen.order.Orders.PaymentMethod;
import cn.edu.nuist.canteen.order.Orders.Status;
import cn.edu.nuist.canteen.order.Orders.Summary;
import cn.edu.nuist.canteen.order.Orders.StateEvent;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
interface OrderMapper {

    String SUMMARY = """
            SELECT o.id, o.stall_id, s.name AS stall_name, c.name AS canteen_name, s.floor_number,
                   o.status, o.total, o.reason,
                   o.pickup_code, o.delivered_at, o.created_at, o.payment_method,
                   o.pickup_biz_date, o.pickup_number
            FROM meal_orders o JOIN stalls s ON s.id = o.stall_id
            JOIN canteens c ON c.id = s.canteen_id
            """;

    @Select("SELECT id FROM accounts WHERE id = #{dinerId} FOR UPDATE")
    Long lockDiner(long dinerId);

    // Read the staff status under the stall lock, including changes after an earlier snapshot read.
    @Select("SELECT s.accepting_orders AND EXISTS (" + StallAvailability.ENABLED_STAFF + "FOR SHARE)"
            + " FROM stalls s WHERE s.id = #{stallId} AND s.archived_at IS NULL FOR SHARE OF s")
    Boolean lockStall(long stallId);

    String REQUESTED_DISHES = """
            FROM dishes d JOIN daily_menu_stock s ON s.dish_id = d.id AND s.biz_date = #{bizDate}
            WHERE d.stall_id = #{stallId} AND d.id IN
            <foreach collection="dishIds" item="id" open="(" separator="," close=")">
                #{id}
            </foreach>
            """;

    @Select("<script>SELECT EXISTS (SELECT 1 " + REQUESTED_DISHES + " AND s.remaining_stock IS NOT NULL)</script>")
    boolean hasLimitedStock(long stallId, List<Long> dishIds, LocalDate bizDate);

    @Select("<script>SELECT d.id AS dish_id, d.name AS dish_name, s.sale_price AS unit_price,"
            + " s.remaining_stock AS stock, s.id AS daily_stock_id " + REQUESTED_DISHES + """
            AND d.sale_status = 'AVAILABLE'
            <choose>
                <when test="limited">ORDER BY d.id FOR UPDATE OF s FOR SHARE OF d</when>
                <otherwise>AND s.remaining_stock IS NULL ORDER BY d.id FOR SHARE</otherwise>
            </choose>
            </script>
            """)
    List<DishQuote> lockAvailableDishes(long stallId, List<Long> dishIds, LocalDate bizDate, boolean limited);

    @Update("""
            UPDATE order_items i JOIN daily_menu_stock s ON s.id = i.daily_stock_id
            SET s.remaining_stock = s.remaining_stock - i.quantity, i.stock_reserved = TRUE
            WHERE i.order_id = #{orderId} AND s.remaining_stock IS NOT NULL
            """)
    void reserveStock(long orderId);

    @Update("""
            UPDATE order_items i JOIN daily_menu_stock s ON s.id = i.daily_stock_id
            SET s.remaining_stock = s.remaining_stock + i.quantity, i.stock_reserved = FALSE
            WHERE i.order_id = #{orderId} AND i.stock_reserved = TRUE
            """)
    void releaseStock(long orderId);

    @Update("""
            UPDATE dishes d JOIN order_items i ON i.dish_id = d.id
            SET d.stock = d.stock + i.quantity, i.stock_reserved = FALSE
            WHERE i.order_id = #{orderId} AND i.daily_stock_id IS NULL AND i.stock_reserved = TRUE
            """)
    void releaseLegacyStock(long orderId);

    @Select(SUMMARY + "WHERE o.diner_id = #{dinerId} AND o.request_id = #{requestId}")
    Summary findByRequest(long dinerId, String requestId);

    @Select("SELECT diner_id FROM meal_orders WHERE id = #{orderId}")
    long findDinerId(long orderId);

    @Select(SUMMARY + "WHERE o.diner_id = #{dinerId} ORDER BY o.id DESC")
    List<Summary> findByDiner(long dinerId);

    @Select(SUMMARY + "WHERE o.stall_id = #{stallId} ORDER BY o.id DESC")
    List<Summary> findByStall(long stallId);

    @Select(SUMMARY + "WHERE o.id = #{orderId} AND o.diner_id = #{dinerId}")
    Summary findDinerOrder(long orderId, long dinerId);

    @Select(SUMMARY + "WHERE o.id = #{orderId} AND o.stall_id = #{stallId}")
    Summary findStallOrder(long orderId, long stallId);

    @Select(SUMMARY + "WHERE o.id = #{orderId} AND o.stall_id = #{stallId} FOR UPDATE OF o")
    Summary lockStallOrder(long orderId, long stallId);

    @Select(SUMMARY + "WHERE o.stall_id = #{stallId} AND o.status = 'READY' AND o.pickup_code = #{pickupCode}")
    Summary findPickup(long stallId, String pickupCode);

    @Select(SUMMARY + """
            WHERE o.stall_id = #{stallId} AND o.pickup_biz_date = #{bizDate}
              AND o.status = 'READY' AND o.pickup_number = #{pickupNumber}
            """)
    Summary findNumberedPickup(long stallId, LocalDate bizDate, int pickupNumber);

    @Select("""
            SELECT e.id, e.actor_id, a.username AS actor_username,
                   e.previous_status, e.new_status, e.reason, e.created_at
            FROM order_state_events e JOIN accounts a ON a.id = e.actor_id
            WHERE e.order_id = #{orderId}
            ORDER BY e.id
            """)
    List<StateEvent> findStateEvents(long orderId);

    @Select("""
            SELECT dish_id, dish_name, unit_price, quantity, daily_stock_id
            FROM order_items WHERE order_id = #{orderId}
            ORDER BY dish_id
            """)
    List<Line> findLines(long orderId);

    @Insert("""
            INSERT INTO stall_pickup_sequences (stall_id, biz_date, last_number)
            VALUES (#{stallId}, #{bizDate}, 1)
            ON DUPLICATE KEY UPDATE last_number = last_number + 1
            """)
    void incrementPickupNumber(long stallId, LocalDate bizDate);

    @Select("""
            SELECT last_number FROM stall_pickup_sequences
            WHERE stall_id = #{stallId} AND biz_date = #{bizDate} FOR UPDATE
            """)
    int readPickupNumber(long stallId, LocalDate bizDate);

    @Insert("""
            INSERT INTO meal_orders (diner_id, stall_id, request_id, status, total, payment_method,
                                     pickup_biz_date, pickup_number)
            VALUES (#{dinerId}, #{stallId}, #{requestId}, 'PREPARING', #{total}, #{paymentMethod},
                    #{bizDate}, #{pickupNumber})
            """)
    void insertOrder(long dinerId, long stallId, String requestId, BigDecimal total, PaymentMethod paymentMethod,
                     LocalDate bizDate, int pickupNumber);

    @Insert("""
            <script>
            INSERT INTO order_items (order_id, dish_id, dish_name, unit_price, quantity, daily_stock_id) VALUES
            <foreach collection="items" item="line" separator=",">
                (#{orderId}, #{line.dishId}, #{line.dishName}, #{line.unitPrice}, #{line.quantity}, #{line.dailyStockId})
            </foreach>
            </script>
            """)
    void insertLines(long orderId, List<Line> items);

    @Update("""
            UPDATE meal_orders SET status = 'CANCELLED'
            WHERE id = #{orderId} AND diner_id = #{dinerId} AND status = 'PENDING'
            """)
    int cancel(long orderId, long dinerId);

    @Update("""
            UPDATE meal_orders SET status = #{status}, reason = #{reason,jdbcType=VARCHAR}
            WHERE id = #{orderId} AND stall_id = #{stallId} AND status = 'PENDING'
            """)
    int decide(long orderId, long stallId, Status status, String reason);

    @Update("""
            UPDATE meal_orders SET status = 'READY', pickup_biz_date = #{bizDate}, pickup_number = #{pickupNumber}
            WHERE id = #{orderId} AND stall_id = #{stallId} AND status IN ('PENDING', 'PREPARING')
            """)
    int markReady(long orderId, long stallId, LocalDate bizDate, int pickupNumber);

    @Update("""
            UPDATE meal_orders
            SET status = 'COMPLETED', delivered_at = CURRENT_TIMESTAMP(6), pickup_code = NULL
            WHERE id = #{orderId} AND stall_id = #{stallId} AND status = 'READY' AND pickup_code = #{pickupCode}
            """)
    int complete(long orderId, long stallId, String pickupCode);

    @Update("""
            UPDATE meal_orders SET status = 'COMPLETED', delivered_at = CURRENT_TIMESTAMP(6)
            WHERE id = #{orderId} AND stall_id = #{stallId} AND status = 'READY'
              AND pickup_biz_date = #{bizDate} AND pickup_number = #{pickupNumber}
            """)
    int completeNumbered(long orderId, long stallId, LocalDate bizDate, int pickupNumber);

    @Update("""
            UPDATE meal_orders SET status = 'VOIDED', reason = #{reason}, pickup_code = NULL
            WHERE id = #{orderId} AND stall_id = #{stallId} AND status IN ('PREPARING', 'READY')
            """)
    int voidOrder(long orderId, long stallId, String reason);

    @Update("""
            UPDATE meal_orders SET status = 'NO_SHOW', pickup_code = NULL
            WHERE id = #{orderId} AND stall_id = #{stallId} AND status = 'READY'
            """)
    int markNoShow(long orderId, long stallId);

    @Insert("""
            INSERT INTO order_state_events (order_id, actor_id, previous_status, new_status, reason)
            VALUES (#{orderId}, #{actorId}, #{previous,jdbcType=VARCHAR}, #{next}, #{reason,jdbcType=VARCHAR})
            """)
    void recordState(long orderId, long actorId, Status previous, Status next, String reason);
}
