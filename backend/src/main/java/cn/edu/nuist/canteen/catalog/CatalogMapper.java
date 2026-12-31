package cn.edu.nuist.canteen.catalog;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import cn.edu.nuist.canteen.catalog.Catalog.Canteen;
import cn.edu.nuist.canteen.catalog.Catalog.Dish;
import cn.edu.nuist.canteen.catalog.Catalog.SaleStatus;
import cn.edu.nuist.canteen.catalog.Catalog.Stall;
import cn.edu.nuist.canteen.catalog.Catalog.StallInfo;
import cn.edu.nuist.canteen.catalog.Catalog.WaitingCount;

import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
interface CatalogMapper {

    @Select("SELECT id, name FROM canteens ORDER BY id")
    List<Canteen> findCanteens();

    @Select("SELECT id, name FROM canteens WHERE id = #{id}")
    Canteen findCanteen(long id);

    @Insert("INSERT INTO canteens (name) VALUES (#{name})")
    void insertCanteen(String name);

    @Update("UPDATE canteens SET name = #{name} WHERE id = #{id}")
    int renameCanteen(long id, String name);

    @Delete("DELETE FROM canteens WHERE id = #{id}")
    int deleteCanteen(long id);

    String STALL_COLUMNS = """
            SELECT s.id, s.canteen_id, c.name AS canteen_name, s.floor_number, s.name, s.accepting_orders
            """;
    String STALL_TABLES = " FROM stalls s JOIN canteens c ON c.id = s.canteen_id ";
    String ACTIVE_STALL = "WHERE s.archived_at IS NULL ";
    String WAITING_STATUS = "status IN ('PENDING', 'PREPARING', 'READY')";

    @Select(STALL_COLUMNS + STALL_TABLES + ACTIVE_STALL + "AND s.canteen_id = #{canteenId} ORDER BY s.floor_number, s.id")
    List<StallInfo> findStalls(long canteenId);

    @Select(STALL_COLUMNS + STALL_TABLES + ACTIVE_STALL + "AND s.id = #{stallId}")
    StallInfo findStallInfo(long stallId);

    @Select(STALL_COLUMNS + STALL_TABLES + ACTIVE_STALL + "ORDER BY s.canteen_id, s.floor_number, s.id")
    List<StallInfo> findAllStalls();

    @Select("SELECT id FROM stalls WHERE id = #{stallId} AND archived_at IS NULL FOR UPDATE")
    Long lockActiveStall(long stallId);

    @Select("""
            SELECT EXISTS (SELECT 1 FROM meal_orders
                WHERE stall_id = #{stallId} AND status IN ('PENDING', 'PREPARING', 'READY'))
            """)
    boolean hasUnfinishedOrders(long stallId);

    @Update("UPDATE stalls SET archived_at = CURRENT_TIMESTAMP(6), accepting_orders = FALSE WHERE id = #{stallId}")
    void archiveStall(long stallId);

    @Insert("""
            INSERT INTO stalls (canteen_id, name, floor_number)
            SELECT id, #{name}, #{floorNumber} FROM canteens WHERE id = #{canteenId}
            """)
    int insertStall(long canteenId, String name, int floorNumber);

    @Update("""
            UPDATE stalls s JOIN canteens c ON c.id = #{canteenId}
            SET s.canteen_id = c.id, s.name = #{name}, s.floor_number = #{floorNumber}
            WHERE s.id = #{stallId} AND s.archived_at IS NULL
            """)
    int updateStall(long stallId, long canteenId, String name, int floorNumber);

    // A single stall uses a constant ID and a covering index range scan.
    @Select(STALL_COLUMNS + ", (SELECT COUNT(DISTINCT diner_id) FROM meal_orders WHERE stall_id = s.id AND "
            + WAITING_STATUS + ") AS waiting_diners" + STALL_TABLES + ACTIVE_STALL + "AND s.id = #{stallId}")
    Stall findStall(long stallId);

    @Select("""
            <script>
            SELECT stall_id, COUNT(DISTINCT diner_id) AS diners
            FROM meal_orders WHERE stall_id IN
            <foreach collection="ids" item="id" open="(" separator="," close=")">#{id}</foreach>
            AND
            """ + WAITING_STATUS + " GROUP BY stall_id</script>")
    List<WaitingCount> countWaitingDiners(List<Long> ids);

    @Select("""
            SELECT d.id, d.name, s.sale_price AS price,
                   IF(s.remaining_stock = 0, 'SOLD_OUT', d.sale_status) AS sale_status,
                   d.photo_id, s.remaining_stock AS stock
            FROM dishes d JOIN daily_menu_stock s ON s.dish_id = d.id AND s.biz_date = #{bizDate}
            WHERE d.stall_id = #{stallId} AND d.sale_status <> 'OFF_SHELF'
            ORDER BY d.id
            """)
    List<Dish> findPublicDishes(long stallId, LocalDate bizDate);

    @Select("""
            SELECT id, name, price, sale_status, photo_id, default_stock AS stock
            FROM dishes WHERE stall_id = #{stallId}
            ORDER BY id
            """)
    List<Dish> findAllDishes(long stallId);

    @Select("""
            SELECT id, name, price, sale_status, photo_id, default_stock AS stock
            FROM dishes WHERE stall_id = #{stallId} AND id = #{dishId}
            """)
    Dish findDish(long stallId, long dishId);

    @Select("""
            SELECT d.photo_id, d.photo FROM dishes d JOIN stalls s ON s.id = d.stall_id
            WHERE d.photo_id = #{photoId} AND s.archived_at IS NULL
              AND (d.sale_status <> 'OFF_SHELF' OR d.stall_id = #{ownerId})
            """)
    DishPhoto findPhoto(String photoId, Long ownerId);

    @Update("UPDATE stalls SET accepting_orders = #{acceptingOrders} WHERE id = #{stallId} AND archived_at IS NULL")
    void setAcceptingOrders(long stallId, boolean acceptingOrders);

    @Insert("""
            INSERT INTO dishes (stall_id, name, price, sale_status, default_stock, photo_id, photo)
            VALUES (#{stallId}, #{name}, #{price}, #{saleStatus}, #{stock}, #{image.photoId}, #{image.photo})
            """)
    void insertDish(long stallId, String name, BigDecimal price, SaleStatus saleStatus, Integer stock, DishPhoto image);

    @Update("UPDATE dishes SET sale_status = #{status} WHERE stall_id = #{stallId} AND id = #{dishId}")
    void setSaleStatus(long stallId, long dishId, SaleStatus status);

    @Update("""
            <script>
            UPDATE dishes SET name = #{input.name}, price = #{input.price}, sale_status = #{input.saleStatus}
            <if test="input.stock != null or input.unlimited">
                , default_stock = #{input.stock}
            </if>
            <if test="image != null or input.removePhoto">
                , photo_id = #{image.photoId}, photo = #{image.photo}
            </if>
            WHERE stall_id = #{stallId} AND id = #{dishId}
            <if test="input.stock != null or input.unlimited">
                AND default_stock &lt;=&gt; #{input.previousStock}
            </if>
            </script>
            """)
    int updateDish(long stallId, long dishId, StaffCatalogController.DishInput input, DishPhoto image);
}
