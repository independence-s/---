package cn.edu.nuist.canteen.catalog;

import java.math.BigDecimal;

import cn.edu.nuist.canteen.account.CanteenPrincipal;
import cn.edu.nuist.canteen.catalog.Catalog.Dish;
import cn.edu.nuist.canteen.catalog.Catalog.Menu;
import cn.edu.nuist.canteen.catalog.Catalog.SaleStatus;
import cn.edu.nuist.canteen.catalog.Catalog.Stall;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/staff")
class StaffCatalogController {

    private final CatalogMapper catalog;

    StaffCatalogController(CatalogMapper catalog) {
        this.catalog = catalog;
    }

    @GetMapping("/stall")
    Menu menu(@AuthenticationPrincipal CanteenPrincipal principal) {
        long stallId = principal.stallId();
        return new Menu(catalog.findStall(stallId), catalog.findAllDishes(stallId));
    }

    @PatchMapping("/stall")
    Stall changeAcceptingOrders(@AuthenticationPrincipal CanteenPrincipal principal,
            @Valid @RequestBody StallSettings settings) {
        long stallId = principal.stallId();
        catalog.setAcceptingOrders(stallId, settings.acceptingOrders());
        return catalog.findStall(stallId);
    }

    @PostMapping("/dishes")
    @ResponseStatus(HttpStatus.CREATED)
    void createDish(@AuthenticationPrincipal CanteenPrincipal principal, @Valid @RequestBody DishInput input) {
        catalog.insertDish(principal.stallId(), input.name().strip(), input.price(), input.saleStatus());
    }

    @PutMapping("/dishes/{dishId}")
    Dish updateDish(@AuthenticationPrincipal CanteenPrincipal principal, @PathVariable long dishId,
            @Valid @RequestBody DishInput input) {
        long stallId = principal.stallId();
        catalog.updateDish(stallId, dishId, input.name().strip(), input.price(), input.saleStatus());
        var dish = catalog.findDish(stallId, dishId);
        if (dish == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "菜品不存在");
        }
        return dish;
    }

    record DishInput(
            @NotBlank @Size(max = 80) String name,
            @NotNull @DecimalMin("0.00") @Digits(integer = 8, fraction = 2) BigDecimal price,
            @NotNull SaleStatus saleStatus) {
    }

    record StallSettings(@NotNull Boolean acceptingOrders) {
    }
}
