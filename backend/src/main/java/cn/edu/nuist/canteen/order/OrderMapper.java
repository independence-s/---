package cn.edu.nuist.canteen.order;

import java.math.BigDecimal;
import java.util.List;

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
                   o.pickup_code, o.delivered_at, o.created_at, o.payment_method
            FROM meal_orders o JOIN stalls s ON s.id = o.stall_id
            JOIN canteens c ON c.id = s.canteen_id
            """;

    @Select("SELECT id FROM accounts WHERE id = #{dinerId} FOR UPDATE")
    Long lockDiner(long dinerId);

    @Select("SELECT accepting_orders FROM stalls WHERE id = #{stallId} FOR SHARE")
    Boolean lockStall(long stallId);

    String REQUESTED_DISHES = """
            FROM dishes WHERE stall_id = #{stallId} AND id IN
            <foreach collection="dishIds" item="id" open="(" separator="," close=")">
                #{id}
            </foreach>
            """;

    @Select("<script>SELECT EXISTS (SELECT 1 " + REQUESTED_DISHES + " AND stock IS NOT NULL)</script>")
    boolean hasLimitedStock(long stallId, List<Long> dishIds);

    @Select("<script>SELECT id AS dish_id, name AS dish_name, price AS unit_price, stock " + REQUESTED_DISHES + """
            AND sale_status = 'AVAILABLE'
            <choose>
                <when test="limited">ORDER BY id FOR UPDATE</when>
                <otherwise>AND stock IS NULL ORDER BY id FOR SHARE</otherwise>
            </choose>
            </script>
            """)
    List<DishQuote> lockAvailableDishes(long stallId, List<Long> dishIds, boolean limited);

    @Update("""
            UPDATE dishes d JOIN order_items i ON i.dish_id = d.id
            SET d.stock = d.stock - i.quantity, i.stock_reserved = TRUE
            WHERE i.order_id = #{orderId} AND d.stock IS NOT NULL
            """)
    void reserveStock(long orderId);

    @Update("""
            UPDATE dishes d JOIN order_items i ON i.dish_id = d.id
            SET d.stock = d.stock + i.quantity, i.stock_reserved = FALSE
            WHERE i.order_id = #{orderId} AND i.stock_reserved = TRUE
            """)
    void releaseStock(long orderId);

    @Select(SUMMARY + "WHERE o.diner_id = #{dinerId} AND o.request_id = #{requestId}")
    Summary findByRequest(long dinerId, String requestId);

    @Select(SUMMARY + "WHERE o.diner_id = #{dinerId} ORDER BY o.id DESC")
    List<Summary> findByDiner(long dinerId);

    @Select(SUMMARY + "WHERE o.stall_id = #{stallId} ORDER BY o.id DESC")
    List<Summary> findByStall(long stallId);

    @Select(SUMMARY + "WHERE o.id = #{orderId} AND o.diner_id = #{dinerId}")
    Summary findDinerOrder(long orderId, long dinerId);

    @Select(SUMMARY + "WHERE o.id = #{orderId} AND o.stall_id = #{stallId}")
    Summary findStallOrder(long orderId, long stallId);

    @Select(SUMMARY + "WHERE o.id = #{orderId} AND o.stall_id = #{stallId} FOR UPDATE")
    Summary lockStallOrder(long orderId, long stallId);

    @Select(SUMMARY + "WHERE o.stall_id = #{stallId} AND o.status = 'READY' AND o.pickup_code = #{pickupCode}")
    Summary findPickup(long stallId, String pickupCode);

    @Select("""
            SELECT e.id, e.actor_id, a.username AS actor_username,
                   e.previous_status, e.new_status, e.reason, e.created_at
            FROM order_state_events e JOIN accounts a ON a.id = e.actor_id
            WHERE e.order_id = #{orderId}
            ORDER BY e.id
            """)
    List<StateEvent> findStateEvents(long orderId);

    @Select("""
            SELECT dish_id, dish_name, unit_price, quantity
            FROM order_items WHERE order_id = #{orderId}
            ORDER BY dish_id
            """)
    List<Line> findLines(long orderId);

    @Insert("""
            INSERT INTO meal_orders (diner_id, stall_id, request_id, status, total, payment_method)
            VALUES (#{dinerId}, #{stallId}, #{requestId}, 'PENDING', #{total}, #{paymentMethod})
            """)
    void insertOrder(long dinerId, long stallId, String requestId, BigDecimal total, PaymentMethod paymentMethod);

    @Insert("""
            <script>
            INSERT INTO order_items (order_id, dish_id, dish_name, unit_price, quantity) VALUES
            <foreach collection="items" item="line" separator=",">
                (#{orderId}, #{line.dishId}, #{line.dishName}, #{line.unitPrice}, #{line.quantity})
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
            UPDATE meal_orders SET status = 'READY', pickup_code = #{pickupCode}
            WHERE id = #{orderId} AND stall_id = #{stallId} AND status = 'PREPARING'
            """)
    int markReady(long orderId, long stallId, String pickupCode);

    @Update("""
            UPDATE meal_orders
            SET status = 'COMPLETED', delivered_at = CURRENT_TIMESTAMP(6), pickup_code = NULL
            WHERE id = #{orderId} AND stall_id = #{stallId} AND status = 'READY' AND pickup_code = #{pickupCode}
            """)
    int complete(long orderId, long stallId, String pickupCode);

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
