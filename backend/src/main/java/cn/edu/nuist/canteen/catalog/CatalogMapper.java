package cn.edu.nuist.canteen.catalog;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import cn.edu.nuist.canteen.catalog.Catalog.Canteen;
import cn.edu.nuist.canteen.catalog.Catalog.Dish;
import cn.edu.nuist.canteen.catalog.Catalog.SaleStatus;
import cn.edu.nuist.canteen.catalog.Catalog.Stall;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
interface CatalogMapper {

    @Select("SELECT id, name FROM canteens ORDER BY id")
    List<Canteen> findCanteens();

    String STALL_WITH_WAITING_DINERS = """
            SELECT s.id, s.canteen_id, c.name AS canteen_name, s.floor_number, s.name, s.accepting_orders,
                   (SELECT COUNT(DISTINCT o.diner_id)
                    FROM meal_orders o
                    WHERE o.stall_id = s.id AND o.status IN ('PENDING', 'PREPARING')) AS waiting_diners
            FROM stalls s JOIN canteens c ON c.id = s.canteen_id
            """;

    @Select(STALL_WITH_WAITING_DINERS + "WHERE s.canteen_id = #{canteenId} ORDER BY s.floor_number, s.id")
    List<Stall> findStalls(long canteenId);

    @Select(STALL_WITH_WAITING_DINERS + "WHERE s.id = #{stallId}")
    Stall findStall(long stallId);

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
            SELECT photo_id, photo FROM dishes
            WHERE photo_id = #{photoId} AND (sale_status <> 'OFF_SHELF' OR stall_id = #{ownerId})
            """)
    DishPhoto findPhoto(String photoId, Long ownerId);

    @Update("UPDATE stalls SET accepting_orders = #{acceptingOrders} WHERE id = #{stallId}")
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
