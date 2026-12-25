package cn.edu.nuist.canteen.wish;

enum WishStatus {
    SUBMITTED, REVIEWING, ACCEPTED, LIVE, DECLINED;

    boolean acceptsVotes() {
        return this != LIVE && this != DECLINED;
    }

    boolean canMoveTo(WishStatus next) {
        return switch (this) {
            case SUBMITTED -> next == REVIEWING;
            case REVIEWING -> next == ACCEPTED || next == DECLINED;
            case ACCEPTED -> next == LIVE || next == DECLINED;
            case LIVE, DECLINED -> false;
        };
    }
}
