package cn.edu.nuist.canteen.catalog;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
interface DailyPrepMapper {
    @Select("""
            SELECT d.id AS dish_id, d.name, d.sale_status, d.default_stock,
                   y.id AS yesterday_stock_id, y.planned_stock AS yesterday_planned_stock,
                   t.id AS today_stock_id, t.sale_price, t.planned_stock, t.remaining_stock
            FROM dishes d
            LEFT JOIN daily_menu_stock y ON y.dish_id = d.id AND y.biz_date = #{yesterday}
            LEFT JOIN daily_menu_stock t ON t.dish_id = d.id AND t.biz_date = #{today}
            WHERE d.stall_id = #{stallId}
            ORDER BY d.id
            """)
    List<PrepRow> findDraft(long stallId, LocalDate today, LocalDate yesterday);

    @Select("SELECT id FROM stalls WHERE id = #{stallId} FOR UPDATE")
    long lockStall(long stallId);

    @Select("""
            <script>
            SELECT d.id, d.price
            FROM dishes d
            WHERE d.stall_id = #{stallId} AND d.id IN
            <foreach collection="dishIds" item="id" open="(" separator="," close=")">#{id}</foreach>
            AND (d.sale_status &lt;&gt; 'OFF_SHELF' OR EXISTS (
                SELECT 1 FROM daily_menu_stock s WHERE s.dish_id = d.id AND s.biz_date = #{bizDate}
            ))
            ORDER BY d.id FOR SHARE
            </script>
            """)
    List<Template> lockTemplates(long stallId, LocalDate bizDate, List<Long> dishIds);

    @Insert("""
            <script>
            INSERT INTO daily_menu_stock (dish_id, biz_date, sale_price, planned_stock, remaining_stock) VALUES
            <foreach collection="entries" item="entry" separator=",">
                (#{entry.dishId}, #{bizDate}, #{entry.price},
                 #{entry.plannedStock,jdbcType=INTEGER}, #{entry.plannedStock,jdbcType=INTEGER})
            </foreach>
            ON DUPLICATE KEY UPDATE id = daily_menu_stock.id
            </script>
            """)
    void publish(LocalDate bizDate, List<PrepEntry> entries);

    @Update("""
            UPDATE daily_menu_stock s JOIN dishes d ON d.id = s.dish_id
            SET s.planned_stock = s.planned_stock + #{quantity}, s.remaining_stock = s.remaining_stock + #{quantity}
            WHERE s.id = #{stockId} AND s.biz_date = #{bizDate} AND d.stall_id = #{stallId}
              AND s.planned_stock <= 999999 - #{quantity}
            """)
    int restock(long stallId, long stockId, LocalDate bizDate, int quantity);

    @Update("""
            UPDATE daily_menu_stock s JOIN dishes d ON d.id = s.dish_id
            SET s.planned_stock = COALESCE(s.planned_stock - #{previousQuantity,jdbcType=INTEGER}, 0) + #{quantity},
                s.remaining_stock = #{quantity}
            WHERE s.id = #{stockId} AND s.biz_date = #{bizDate} AND d.stall_id = #{stallId}
              AND s.remaining_stock <=> #{previousQuantity,jdbcType=INTEGER}
              AND COALESCE(s.planned_stock - s.remaining_stock, 0) <= 999999 - #{quantity}
            """)
    int setRemaining(long stallId, long stockId, LocalDate bizDate, int quantity, Integer previousQuantity);

    record PrepRow(long dishId, String name, Catalog.SaleStatus saleStatus, Integer defaultStock,
                   Long yesterdayStockId, Integer yesterdayPlannedStock, Long todayStockId,
                   BigDecimal salePrice, Integer plannedStock, Integer remainingStock) {
    }

    record Template(long id, BigDecimal price) {
    }

    record PrepEntry(long dishId, BigDecimal price, Integer plannedStock) {
    }
}
