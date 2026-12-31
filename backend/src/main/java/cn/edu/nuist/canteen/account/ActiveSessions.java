package cn.edu.nuist.canteen.account;

import org.springframework.stereotype.Component;

@Component
public class ActiveSessions {
    private final AccountMapper accounts;

    ActiveSessions(AccountMapper accounts) {
        this.accounts = accounts;
    }

    public boolean isActive(CanteenPrincipal principal) {
        return accounts.hasActiveSession(principal.accountId(), principal.sessionVersion());
    }
}
