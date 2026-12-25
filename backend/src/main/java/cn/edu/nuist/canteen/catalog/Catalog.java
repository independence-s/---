package cn.edu.nuist.canteen.catalog;

import java.math.BigDecimal;
import java.util.List;

final class Catalog {

    private Catalog() {
    }

    record Canteen(long id, String name) {
    }

    record Stall(long id, long canteenId, String canteenName, int floorNumber, String name,
                 boolean acceptingOrders, long waitingDiners) {
    }

    record StallInfo(long id, long canteenId, String canteenName, int floorNumber, String name,
                     boolean acceptingOrders) {
    }

    record Dish(long id, String name, BigDecimal price, SaleStatus saleStatus, String photoId, Integer stock) {
    }

    record Menu(Stall stall, List<Dish> dishes) {
    }

    enum SaleStatus {
        AVAILABLE, SOLD_OUT, OFF_SHELF
    }
}
