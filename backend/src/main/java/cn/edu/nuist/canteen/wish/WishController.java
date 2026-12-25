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
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
class WishController {

    private final WishMapper wishes;
    private final WishService service;

    WishController(WishMapper wishes, WishService service) {
        this.wishes = wishes;
        this.service = service;
    }

    @PostMapping("/wishes")
    @ResponseStatus(HttpStatus.CREATED)
    void submit(@AuthenticationPrincipal CanteenPrincipal diner, @Valid @RequestBody WishInput input) {
        service.submit(diner.accountId(), input);
    }

    @GetMapping("/wishes")
    List<Wish> myWishes(@AuthenticationPrincipal CanteenPrincipal diner) {
        return wishes.findByDiner(diner.accountId());
    }

    @GetMapping("/wishes/wall")
    List<Wish> wall(@AuthenticationPrincipal CanteenPrincipal diner, @RequestParam @Positive long stallId) {
        return wishes.findWall(stallId, diner.accountId());
    }

    @PutMapping("/wishes/{id}/vote")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void vote(@AuthenticationPrincipal CanteenPrincipal diner, @PathVariable long id) {
        service.vote(id, diner.accountId(), true);
    }

    @DeleteMapping("/wishes/{id}/vote")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void withdrawVote(@AuthenticationPrincipal CanteenPrincipal diner, @PathVariable long id) {
        service.vote(id, diner.accountId(), false);
    }

    @GetMapping("/staff/wishes")
    List<Wish> stallWishes(@AuthenticationPrincipal CanteenPrincipal staff) {
        return wishes.findByStall(staff.stallId());
    }

    @PatchMapping("/staff/wishes/{id}/status")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void changeStatus(@AuthenticationPrincipal CanteenPrincipal staff, @PathVariable long id,
                      @Valid @RequestBody StatusInput input) {
        service.transition(id, staff.stallId(), input);
    }

    record WishInput(@NotNull @Positive Long stallId, @NotBlank @Size(max = 80) String dishName,
                     @Size(max = 240) String note, Boolean publishOnWall, Boolean publishNote) {
        WishInput {
            if (dishName != null) dishName = dishName.strip();
            note = note == null || note.isBlank() ? null : note.strip();
            publishOnWall = Boolean.TRUE.equals(publishOnWall);
            publishNote = publishOnWall && Boolean.TRUE.equals(publishNote);
        }
    }

    record StatusInput(@NotNull WishStatus previous, @NotNull WishStatus next, @Size(max = 240) String note) {
        StatusInput {
            note = note == null || note.isBlank() ? null : note.strip();
        }
    }
}
