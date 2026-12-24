package cn.edu.nuist.canteen.catalog;

import java.util.List;

import cn.edu.nuist.canteen.catalog.Catalog.Canteen;
import cn.edu.nuist.canteen.catalog.Catalog.Menu;
import cn.edu.nuist.canteen.catalog.Catalog.Stall;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/catalog")
class CatalogController {

    private final CatalogMapper catalog;

    CatalogController(CatalogMapper catalog) {
        this.catalog = catalog;
    }

    @GetMapping("/canteens")
    List<Canteen> listCanteens() {
        return catalog.findCanteens();
    }

    @GetMapping("/canteens/{canteenId}/stalls")
    List<Stall> listStalls(@PathVariable long canteenId) {
        return catalog.findStalls(canteenId);
    }

    @GetMapping("/stalls/{stallId}/menu")
    Menu menu(@PathVariable long stallId) {
        var stall = catalog.findStall(stallId);
        if (stall == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "窗口不存在");
        }
        return new Menu(stall, catalog.findPublicDishes(stallId));
    }
}
