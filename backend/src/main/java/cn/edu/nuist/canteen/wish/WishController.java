package cn.edu.nuist.canteen.wish;

import java.util.List;

import cn.edu.nuist.canteen.account.CanteenPrincipal;
import cn.edu.nuist.canteen.wish.WishMapper.Wish;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api")
class WishController {

    private final WishMapper wishes;

    WishController(WishMapper wishes) {
        this.wishes = wishes;
    }

    @PostMapping("/wishes")
    @ResponseStatus(HttpStatus.CREATED)
    void submit(@AuthenticationPrincipal CanteenPrincipal diner, @Valid @RequestBody WishInput input) {
        if (wishes.insert(diner.accountId(), input.stallId(), input.dishName(), input.note()) == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "商家不存在");
        }
    }

    @GetMapping("/wishes")
    List<Wish> myWishes(@AuthenticationPrincipal CanteenPrincipal diner) {
        return wishes.findByDiner(diner.accountId());
    }

    @GetMapping("/staff/wishes")
    List<Wish> stallWishes(@AuthenticationPrincipal CanteenPrincipal staff) {
        return wishes.findByStall(staff.stallId());
    }

    record WishInput(@NotNull @Positive Long stallId, @NotBlank @Size(max = 80) String dishName,
                     @Size(max = 240) String note) {
        WishInput {
            if (dishName != null) dishName = dishName.strip();
            note = note == null || note.isBlank() ? null : note.strip();
        }
    }
}
