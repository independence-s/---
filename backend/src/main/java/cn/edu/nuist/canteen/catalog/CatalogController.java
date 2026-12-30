package cn.edu.nuist.canteen.catalog;

import java.util.List;

import cn.edu.nuist.canteen.account.CanteenPrincipal;
import cn.edu.nuist.canteen.catalog.Catalog.Canteen;
import cn.edu.nuist.canteen.catalog.Catalog.Menu;
import cn.edu.nuist.canteen.catalog.Catalog.Stall;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/catalog")
class CatalogController {

    private final CatalogMapper catalog;
    private final StallQueries stalls;

    CatalogController(CatalogMapper catalog, StallQueries stalls) {
        this.catalog = catalog;
        this.stalls = stalls;
    }

    @GetMapping(value = "/photos/{photoId}", produces = MediaType.IMAGE_JPEG_VALUE)
    byte[] photo(@PathVariable String photoId, @AuthenticationPrincipal CanteenPrincipal principal) {
        var image = catalog.findPhoto(photoId, principal == null ? null : principal.stallId());
        if (image == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "图片不存在");
        }
        return image.photo();
    }

    @GetMapping("/canteens")
    List<Canteen> listCanteens() {
        return catalog.findCanteens();
    }

    @GetMapping("/canteens/{canteenId}/stalls")
    List<Stall> listStalls(@PathVariable long canteenId) {
        return stalls.forCanteen(canteenId);
    }

    @GetMapping("/stalls/{stallId}/menu")
    Menu menu(@PathVariable long stallId) {
        var stall = stalls.forMenu(stallId);
        if (stall == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "商家不存在");
        }
        return new Menu(stall, catalog.findPublicDishes(stallId, BusinessDay.today()));
    }
}
