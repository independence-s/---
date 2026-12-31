package cn.edu.nuist.canteen.wish;

import cn.edu.nuist.canteen.wish.WishController.StatusInput;
import cn.edu.nuist.canteen.wish.WishController.WishInput;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
class WishService {

    private final WishMapper wishes;

    WishService(WishMapper wishes) {
        this.wishes = wishes;
    }

    @Transactional
    public void submit(long dinerId, WishInput input) {
        String titleKey = input.publishOnWall() ? input.dishName().replaceAll("[\\p{Z}\\s]+", "") : null;
        if ("".equals(titleKey)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请填写菜名");
        try {
            if (wishes.insert(dinerId, input.stallId(), input.dishName(), input.note(), titleKey, input.publishNote()) == 0) {
                throw new ResponseStatusException(HttpStatus.NOT_FOUND, "商家不存在");
            }
        } catch (DuplicateKeyException duplicate) {
            throw conflict("本店已有相同心愿，请给已有心愿点「我也想吃」。");
        }
        if (titleKey != null) {
            wishes.addVote(wishes.findActiveId(input.stallId(), titleKey), dinerId);
        }
    }

    @Transactional
    public void vote(long id, long dinerId, boolean support) {
        WishStatus status = wishes.lockWallStatus(id, support);
        if (status == null) throw notFound();
        if (support) {
            if (!status.acceptsVotes()) throw conflict("该心愿已处理完毕。");
            wishes.addVote(id, dinerId);
        } else {
            wishes.removeVote(id, dinerId);
        }
    }

    void transition(long id, long stallId, StatusInput input) {
        WishStatus current = wishes.findStatusForStall(id, stallId);
        if (current == null) throw notFound();
        if (current != input.previous() || !current.canMoveTo(input.next())
                || wishes.updateStatus(id, stallId, current, input.next(), input.note()) == 0) {
            throw conflict("心愿状态已变化，请刷新后选择可用的处理状态。");
        }
    }

    private static ResponseStatusException notFound() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "心愿不存在");
    }

    private static ResponseStatusException conflict(String reason) {
        return new ResponseStatusException(HttpStatus.CONFLICT, reason);
    }
}
