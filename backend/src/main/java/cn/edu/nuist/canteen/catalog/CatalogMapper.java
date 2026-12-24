package cn.edu.nuist.canteen.catalog;

import java.math.BigDecimal;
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

    @Select("""
            SELECT id, canteen_id, name, accepting_orders
            FROM stalls WHERE canteen_id = #{canteenId}
            ORDER BY id
            """)
    List<Stall> findStalls(long canteenId);

    @Select("""
            SELECT id, canteen_id, name, accepting_orders
            FROM stalls WHERE id = #{stallId}
            """)
    Stall findStall(long stallId);

    @Select("""
            SELECT id, name, price, sale_status
            FROM dishes WHERE stall_id = #{stallId} AND sale_status <> 'OFF_SHELF'
            ORDER BY id
            """)
    List<Dish> findPublicDishes(long stallId);

    @Select("""
            SELECT id, name, price, sale_status
            FROM dishes WHERE stall_id = #{stallId}
            ORDER BY id
            """)
    List<Dish> findAllDishes(long stallId);

    @Select("""
            SELECT id, name, price, sale_status
            FROM dishes WHERE stall_id = #{stallId} AND id = #{dishId}
            """)
    Dish findDish(long stallId, long dishId);

    @Update("UPDATE stalls SET accepting_orders = #{acceptingOrders} WHERE id = #{stallId}")
    void setAcceptingOrders(long stallId, boolean acceptingOrders);

    @Insert("""
            INSERT INTO dishes (stall_id, name, price, sale_status)
            VALUES (#{stallId}, #{name}, #{price}, #{saleStatus})
            """)
    void insertDish(long stallId, String name, BigDecimal price, SaleStatus saleStatus);

    @Update("""
            UPDATE dishes SET name = #{name}, price = #{price}, sale_status = #{saleStatus}
            WHERE stall_id = #{stallId} AND id = #{dishId}
            """)
    void updateDish(long stallId, long dishId, String name, BigDecimal price, SaleStatus saleStatus);
}
