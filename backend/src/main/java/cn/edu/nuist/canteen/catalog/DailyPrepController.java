package cn.edu.nuist.canteen.catalog;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;

import cn.edu.nuist.canteen.account.CanteenPrincipal;
import cn.edu.nuist.canteen.catalog.DailyPrepMapper.PrepEntry;
import cn.edu.nuist.canteen.catalog.DailyPrepMapper.PrepRow;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/staff/daily-prep")
class DailyPrepController {
    private final DailyPrepMapper prep;

    DailyPrepController(DailyPrepMapper prep) {
        this.prep = prep;
    }

    @GetMapping
    Draft draft(@AuthenticationPrincipal CanteenPrincipal principal) {
        return draft(principal.stallId(), BusinessDay.today());
    }

    @PostMapping
    @Transactional
    public Draft confirm(@AuthenticationPrincipal CanteenPrincipal principal, @Valid @RequestBody Confirmation input) {
        long stallId = principal.stallId();
        prep.lockStall(stallId);
        LocalDate today = requireToday(input.bizDate());

        var quantities = new HashMap<Long, Integer>();
        for (var item : input.items()) {
            if (quantities.containsKey(item.dishId())) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "每道菜只能提交一次");
            }
            quantities.put(item.dishId(), item.plannedStock());
        }
        var templates = prep.lockTemplates(stallId, today, quantities.keySet().stream().sorted().toList());
        if (templates.size() != quantities.size()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "有菜品已下架或不属于本店，请刷新备菜草稿");
        }
        var entries = templates.stream()
                .map(template -> new PrepEntry(template.id(), template.price(), quantities.get(template.id())))
                .toList();
        prep.publish(today, entries);
        return draft(stallId, today);
    }

    @PostMapping("/{stockId}/restock")
    Draft restock(@AuthenticationPrincipal CanteenPrincipal principal, @PathVariable long stockId,
                  @Valid @RequestBody Restock input) {
        long stallId = principal.stallId();
        LocalDate today = requireToday(input.bizDate());
        if (prep.restock(stallId, stockId, today, input.quantity()) == 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "无法补货，请核对菜品和备菜量上限");
        }
        return draft(stallId, today);
    }

    @PutMapping("/{stockId}/remaining-stock")
    @Transactional
    public Draft setRemaining(@AuthenticationPrincipal CanteenPrincipal principal, @PathVariable long stockId,
                              @Valid @RequestBody RemainingStock input) {
        long stallId = principal.stallId();
        LocalDate today = requireToday(input.bizDate());
        prep.lockStall(stallId);
        if (prep.setRemaining(stallId, stockId, today, input.quantity(), input.previousQuantity()) == 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "今日余量已变化或超出备菜量上限，请核对后重试");
        }
        return draft(stallId, today);
    }

    private Draft draft(long stallId, LocalDate today) {
        return new Draft(today, prep.findDraft(stallId, today, today.minusDays(1)));
    }

    private static LocalDate requireToday(LocalDate requestedDate) {
        var today = BusinessDay.today();
        if (!today.equals(requestedDate)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "营业日期已变化，请刷新备菜草稿");
        }
        return today;
    }

    record Draft(LocalDate bizDate, List<PrepRow> items) {
    }

    record Confirmation(@NotNull LocalDate bizDate,
                        @NotNull @Size(min = 1, max = 500) List<@NotNull @Valid Item> items) {
    }

    record Item(@NotNull @Positive Long dishId, @Min(0) @Max(999999) Integer plannedStock) {
    }

    record Restock(@NotNull LocalDate bizDate, @NotNull @Min(1) @Max(999999) Integer quantity) {
    }

    record RemainingStock(@NotNull LocalDate bizDate, @NotNull @Min(0) @Max(999999) Integer quantity,
                          @Min(0) @Max(999999) Integer previousQuantity) {
    }
}
