package cn.edu.nuist.canteen.catalog;

import java.util.List;

import cn.edu.nuist.canteen.catalog.Catalog.Canteen;
import cn.edu.nuist.canteen.catalog.Catalog.StallInfo;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/admin/catalog")
class AdminCatalogController {

    private final CatalogMapper catalog;

    AdminCatalogController(CatalogMapper catalog) {
        this.catalog = catalog;
    }

    @GetMapping
    Overview overview() {
        return new Overview(catalog.findCanteens(), catalog.findAllStalls());
    }

    @PostMapping("/canteens")
    @ResponseStatus(HttpStatus.CREATED)
    void createCanteen(@Valid @RequestBody CanteenInput input) {
        catalog.insertCanteen(input.name());
    }

    @PutMapping("/canteens/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void renameCanteen(@PathVariable long id, @Valid @RequestBody CanteenInput input) {
        if (catalog.renameCanteen(id, input.name()) == 0 && catalog.findCanteen(id) == null) {
            throw notFound("食堂不存在");
        }
    }

    @DeleteMapping("/canteens/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void deleteCanteen(@PathVariable long id) {
        try {
            if (catalog.deleteCanteen(id) == 0) throw notFound("食堂不存在");
        } catch (DataIntegrityViolationException linkedStalls) {
            String reason = catalog.findStalls(id).isEmpty()
                    ? "该食堂关联已删除的商家，需保留供历史记录查询。"
                    : "该食堂仍有商家，请先将商家迁移到其他食堂。";
            throw new ResponseStatusException(HttpStatus.CONFLICT, reason);
        }
    }

    @PostMapping("/stalls")
    @ResponseStatus(HttpStatus.CREATED)
    void createStall(@Valid @RequestBody StallInput input) {
        if (catalog.insertStall(input.canteenId(), input.name(), input.floorNumber()) == 0) {
            throw notFound("食堂不存在");
        }
    }

    @PutMapping("/stalls/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void updateStall(@PathVariable long id, @Valid @RequestBody StallInput input) {
        if (catalog.updateStall(id, input.canteenId(), input.name(), input.floorNumber()) == 0) {
            if (catalog.findCanteen(input.canteenId()) == null) throw notFound("食堂不存在");
            if (catalog.findStallInfo(id) == null) throw notFound("商家不存在");
        }
    }

    @DeleteMapping("/stalls/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Transactional
    public void archiveStall(@PathVariable long id) {
        // A new order takes a shared lock on this stall before it can be created.
        if (catalog.lockActiveStall(id) == null) throw notFound("商家不存在");
        if (catalog.hasUnfinishedOrders(id)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "该商家仍有未完成的订单，请处理后再删除。");
        }
        catalog.archiveStall(id);
    }

    private static ResponseStatusException notFound(String message) {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, message);
    }

    record Overview(List<Canteen> canteens, List<StallInfo> stalls) {
    }

    record CanteenInput(@NotBlank @Size(max = 80) String name) {
        CanteenInput {
            if (name != null) name = name.strip();
        }
    }

    record StallInput(@NotNull @Positive Long canteenId, @NotBlank @Size(max = 80) String name,
                      @NotNull @Positive @Max(32767) Integer floorNumber) {
        StallInput {
            if (name != null) name = name.strip();
        }
    }
}
