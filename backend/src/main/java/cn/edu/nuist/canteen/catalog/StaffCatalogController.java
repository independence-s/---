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
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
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
        return new Menu(requireStall(stallId), catalog.findAllDishes(stallId));
    }

    @PatchMapping("/stall")
    Stall changeAcceptingOrders(@AuthenticationPrincipal CanteenPrincipal principal,
            @Valid @RequestBody StallSettings settings) {
        long stallId = principal.stallId();
        catalog.setAcceptingOrders(stallId, settings.acceptingOrders());
        return requireStall(stallId);
    }

    @PostMapping(value = "/dishes", consumes = MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    void createDish(@AuthenticationPrincipal CanteenPrincipal principal, @Valid @RequestBody DishInput input) {
        createWithPhoto(principal, input, null);
    }

    @PostMapping(value = "/dishes", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    void createWithPhoto(@AuthenticationPrincipal CanteenPrincipal principal,
            @Valid @RequestPart("dish") DishInput input, @RequestPart("photo") MultipartFile photo) {
        catalog.insertDish(principal.stallId(), input.name(), input.price(), input.saleStatus(),
                input.stock(), DishPhoto.from(photo));
    }

    @PutMapping(value = "/dishes/{dishId}", consumes = MediaType.APPLICATION_JSON_VALUE)
    Dish updateDish(@AuthenticationPrincipal CanteenPrincipal principal, @PathVariable long dishId,
            @Valid @RequestBody DishInput input) {
        return updateWithPhoto(principal, dishId, input, null);
    }

    @PutMapping(value = "/dishes/{dishId}", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    Dish updateWithPhoto(@AuthenticationPrincipal CanteenPrincipal principal, @PathVariable long dishId,
            @Valid @RequestPart("dish") DishInput input, @RequestPart("photo") MultipartFile photo) {
        long stallId = principal.stallId();
        int changed = catalog.updateDish(stallId, dishId, input, DishPhoto.from(photo));
        var dish = requireDish(stallId, dishId);
        if (changed == 0 && (input.stock() != null || input.unlimited())
                && !java.util.Objects.equals(input.previousStock(), dish.stock())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "默认备菜量已变化，请重新编辑");
        }
        return dish;
    }

    @PatchMapping("/dishes/{dishId}")
    Dish changeStatus(@AuthenticationPrincipal CanteenPrincipal principal, @PathVariable long dishId,
            @Valid @RequestBody StatusInput input) {
        catalog.setSaleStatus(principal.stallId(), dishId, input.saleStatus());
        return requireDish(principal.stallId(), dishId);
    }

    private Stall requireStall(long stallId) {
        var stall = catalog.findStall(stallId);
        if (stall == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "商家不存在");
        return stall;
    }

    private Dish requireDish(long stallId, long dishId) {
        var dish = catalog.findDish(stallId, dishId);
        if (dish == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "菜品不存在");
        }
        return dish;
    }

    record DishInput(
            @NotBlank @Size(max = 80) String name,
            @NotNull @DecimalMin("0.00") @Digits(integer = 8, fraction = 2) BigDecimal price,
            @NotNull SaleStatus saleStatus,
            @Min(0) @Max(999999) Integer stock, Integer previousStock, Boolean unlimited, Boolean removePhoto) {
        DishInput {
            if (name != null) name = name.strip();
            unlimited = Boolean.TRUE.equals(unlimited);
            removePhoto = Boolean.TRUE.equals(removePhoto);
        }
    }

    record StatusInput(@NotNull SaleStatus saleStatus) {
    }

    record StallSettings(@NotNull Boolean acceptingOrders) {
    }
}
